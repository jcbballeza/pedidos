# Seguridad del servicio de pedidos

Cubre validación de entrada, manejo de secretos y el diseño de autenticación y autorización con
OAuth2 / OIDC. Principio general: **defensa en profundidad**. Cada capa valida lo que le toca y no
confía ciegamente en la anterior.

```
Cliente ──TLS──> LB + Cloud Armor ──> Apigee ──ID token Google──> Cloud Run (pedidos) ──PSC/TLS──> Atlas
  (JWT del IdP +   (WAF OWASP,          (API key, cuota,            (IAM invoker,                 (usuario de
   x-api-key)       rate limit IP)       VerifyJWT, spike)          JWT + scopes, validación)       mínimo privilegio)
```

## 1. Autenticación y autorización (OAuth2 / OIDC)

### Actores y flujos

| Actor | Flujo OAuth2 | Por qué |
|---|---|---|
| Consola de operadores (SPA) | **Authorization Code + PKCE** (OIDC) | Hay un usuario humano; PKCE protege el código en un cliente público sin secreto. Tokens de acceso cortos (5 a 15 min) y refresh token rotativo. |
| POS de tienda, integraciones | **Client Credentials** | Máquina a máquina. Un cliente por sistema (o por tienda), con su secreto en Secret Manager del lado del sistema o, mejor, autenticación con `private_key_jwt`. |
| Pub/Sub → consumidores (push) | **Token OIDC de Google** de la cuenta `pubsub-push` | Cloud Run IAM lo valida; solo esa cuenta tiene `roles/run.invoker` en `pos-adapter` y `notifications`. |
| Apigee → Cloud Run | **Token de identidad de Google** de `apigee-orders` | `orders` no admite `allUsers`; solo Apigee puede invocarlo. |

IdP: cualquier proveedor OIDC (Google Identity Platform, Entra ID, Okta, Keycloak). El contrato
(`contracts/openapi.yaml`) declara los flujos y scopes; el emisor concreto entra por variables.

### Scopes (autorización por operación)

| Scope | Permite |
|---|---|
| `pedidos.leer` | `GET /pedidos`, `GET /pedidos/{id}` |
| `pedidos.escribir` | `POST /pedidos`, `PATCH /pedidos/{id}/estado` |

Cualquier otra ruta responde 403 (`denyAll`). Evolución natural: autorización por tienda con un claim
`tiendas` en el token (un POS solo puede tocar pedidos de su tienda), aplicada en el caso de uso.

### Dónde se valida el token

1. **Apigee (`VJ-Token`, VerifyJWT):** firma con JWKS del IdP, `iss`, `aud`, `exp`/`nbf` con 30 s de
   tolerancia. Se activa con `OIDC_ISSUER`, `OIDC_JWKS` y `OIDC_AUDIENCE` al correr
   `scripts/deploy-apigee.sh`. La API key (`x-api-key`) sigue identificando a la *app* para cuota y
   analítica; no reemplaza al token.
2. **Servicio (Spring Security resource server):** vuelve a validar firma, emisor, audiencia y vigencia,
   y exige el scope. Se activa con:

   ```
   OIDC_ENABLED=true
   SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI=https://<idp>/
   SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_AUDIENCES=api-pedidos
   ```

   ¿Por qué validar dos veces? Si alguien obtiene acceso de red a Cloud Run (error de IAM, otra ruta de
   entrada) el servicio no queda abierto, y la autorización fina (scopes, tienda) vive junto al dominio.
   Para que el JWT llegue intacto, Apigee pone su token de Google en `X-Serverless-Authorization`, que Cloud
   Run usa para IAM y deja `Authorization` libre para la aplicación.

Con `OIDC_ENABLED=false` (valor de la demo actual) el servicio confía en el borde: Apigee con API key
y Cloud Run IAM. Es aceptable para la demo; en producción se activan ambos.

## 2. Validación de entrada

Toda entrada se valida en el borde del hexágono y otra vez en el dominio (invariantes):

| Regla | Dónde |
|---|---|
| Cuerpo máximo 64 KB → 413 | Filtro `LimiteDeTamano`, antes de parsear |
| Campos desconocidos → 400 (evita asignación masiva) | Jackson `fail-on-unknown-properties` |
| Formato de ids, SKU, moneda, cantidades (1 a 999), precio con 2 decimales, 1 a 100 líneas | Bean Validation en los DTO y value objects del dominio |
| Transiciones de estado válidas → 422 | Agregado `Pedido` |
| `Idempotency-Key` con formato `[A-Za-z0-9._:-]{8,128}` | Caso de uso |
| `If-Match` obligatorio en modificaciones → 428 | Controlador |
| Sin consultas dinámicas: filtros construidos con `Filters.eq` tipados (no hay inyección NoSQL de operadores `$`) | Adaptador Mongo |
| Errores sin trazas ni detalles internos (RFC 9457, `codigo` estable) | `ManejadorDeErrores` |
| Mensajes de Pub/Sub validados contra el contrato antes de tocar el POS | `TraductorDeEventos` (capa anticorrupción) |

Cabeceras: CORS con orígenes explícitos (`CORS_ORIGINS`), `Content-Security-Policy: default-src 'none'`,
`X-Content-Type-Options: nosniff` y sin sesión (stateless, sin cookies, así que CSRF no aplica).

## 3. Secretos (Secret Manager)

- La cadena de conexión de Atlas vive en el secreto **`mongo-uri`**. Cloud Run la inyecta como variable
  `MONGO_URI` (`value_source.secret_key_ref`, versión `latest`). No está en el código, ni en la imagen,
  ni en el estado de Terraform (el valor se carga con `gcloud secrets versions add` leyendo con `read -rs`).
- Solo las cuentas de servicio que la necesitan tienen `roles/secretmanager.secretAccessor` **sobre ese
  secreto** (no a nivel proyecto).
- Rotación: se crea un usuario nuevo en Atlas, se agrega una versión del secreto, se despliega una
  revisión nueva de Cloud Run (lee `latest` al arrancar) y se elimina el usuario anterior. Sin downtime.
- El usuario de Atlas debe tener `readWrite` solo sobre `pedidos` y `pos_adapter`; la red es privada (PSC),
  sin IP pública permitida.
- CI/CD sin llaves: GitHub Actions usa **Workload Identity Federation** (sin JSON de cuenta de servicio).
- `terraform.tfvars` (que incluye el secreto del cliente OAuth de IAP) está en `.gitignore`.

## 4. Otras medidas

- **Cuentas de servicio por servicio** con mínimo privilegio: `orders-svc` solo lee el secreto; el relay
  publica en `orders.events`; los consumidores no publican.
- **Cloud Armor:** reglas WAF preconfiguradas (SQLi y XSS) y límite por IP antes de Apigee.
- **IAP** protege la consola de operación (`ops.`) con la identidad de Google del usuario.
- **Imagen:** JRE 21 mínimo, usuario sin privilegios, sin shell de compilación en la imagen final.
- **Logs:** JSON estructurado sin datos personales (se registran ids, no nombres ni direcciones).
- **Dependencias:** `maven-enforcer` prohíbe frameworks en el dominio; Dependabot/escaneo de
  Artifact Registry para CVE de la imagen.
