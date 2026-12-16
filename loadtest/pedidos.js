import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const API = __ENV.API_URL;
const ENCABEZADOS = {
  'Content-Type': 'application/json',
  ...(__ENV.API_KEY ? { 'x-api-key': __ENV.API_KEY } : {}),
  ...(__ENV.TOKEN ? { Authorization: `Bearer ${__ENV.TOKEN}` } : {}),
};
const TIENDAS = 20;
const ESTADOS = ['CREADO', 'CONFIRMADO', 'EN_PREPARACION', 'LISTO'];
const DURACION = __ENV.DURACION || '2m';
const conflictos = new Counter('conflictos_409');

export const options = {
  scenarios: {
    busqueda: {
      executor: 'constant-arrival-rate',
      exec: 'buscar',
      rate: Number(__ENV.RPS_BUSQUEDA || 10),
      timeUnit: '1s',
      duration: DURACION,
      preAllocatedVUs: 10,
      maxVUs: 40,
    },
    cambio_de_estado: {
      executor: 'constant-arrival-rate',
      exec: 'cambiarEstado',
      rate: Number(__ENV.RPS_CAMBIO || 2),
      timeUnit: '1s',
      duration: DURACION,
      preAllocatedVUs: 5,
      maxVUs: 20,
    },
  },
  thresholds: {
    'http_req_duration{operacion:buscar}': ['p(95)<300', 'p(99)<800'],
    'http_req_duration{operacion:cambiar}': ['p(95)<500', 'p(99)<1000'],
    'http_req_duration{operacion:crear}': ['p(95)<500'],
    'http_req_failed{operacion:buscar}': ['rate<0.01'],
    'http_req_failed{operacion:cambiar}': ['rate<0.01'],
  },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  for (let i = 0; i < TIENDAS * 2; i++) crear(`k6-semilla-${Date.now()}-${i}`, i % TIENDAS);
}

function crear(llave, tienda) {
  return http.post(`${API}/pedidos`, JSON.stringify({
    clienteId: `c-${tienda}`,
    tiendaId: `t-k6-${tienda}`,
    lineas: [{ sku: 'K6-1', cantidad: 1, precioUnitario: 199 }],
  }), { headers: { ...ENCABEZADOS, 'Idempotency-Key': llave }, tags: { operacion: 'crear' } });
}

export function buscar() {
  const tienda = Math.floor(Math.random() * TIENDAS);
  const conEstado = Math.random() < 0.5;
  const consulta = `tiendaId=t-k6-${tienda}${conEstado ? `&estado=${ESTADOS[Math.floor(Math.random() * ESTADOS.length)]}` : ''}&limite=20`;
  const r = http.get(`${API}/pedidos?${consulta}`, { headers: ENCABEZADOS, tags: { operacion: 'buscar', name: 'GET /pedidos' } });
  check(r, { 'búsqueda 200': (x) => x.status === 200 });
}

export function cambiarEstado() {
  const creado = crear(`k6-${__VU}-${__ITER}-${Date.now()}`, Math.floor(Math.random() * TIENDAS));
  if (!check(creado, { 'creado 201': (x) => x.status === 201 })) return;
  const id = creado.json('id');
  let version = 1;
  for (const estado of ['CONFIRMADO', 'EN_PREPARACION']) {
    const r = http.patch(`${API}/pedidos/${id}/estado`, JSON.stringify({ estado }), {
      headers: { ...ENCABEZADOS, 'If-Match': `"${version}"` },
      tags: { operacion: 'cambiar', name: 'PATCH /pedidos/{id}/estado' },
    });
    if (r.status === 409) conflictos.add(1);
    if (!check(r, { 'cambio 200': (x) => x.status === 200 })) return;
    version = r.json('version');
  }
}
