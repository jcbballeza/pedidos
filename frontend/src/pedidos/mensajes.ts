import { ErrorDeApi } from '../api/cliente';

export function mensajeDeError(error: unknown): string {
  if (!(error instanceof ErrorDeApi)) return 'Ocurrió un error inesperado.';
  switch (error.codigo) {
    case 'CONFLICTO_DE_VERSION':
      return `Otra persona cambió este pedido${error.versionActual ? ` (ahora va en la versión ${error.versionActual})` : ''}. Ya se recargó; revisa el estado antes de volver a intentarlo.`;
    case 'TRANSICION_INVALIDA':
      return 'Ese cambio de estado ya no es válido para el pedido.';
    case 'IDEMPOTENCY_KEY_REUTILIZADA':
      return 'Este envío ya se usó con otros datos. Vuelve a capturar el pedido.';
    case 'PEDIDO_NO_ENCONTRADO':
      return 'El pedido no existe.';
    case 'DATO_INVALIDO':
    case 'SOLICITUD_INVALIDA':
      return error.message || 'Revisa los datos capturados.';
    default:
      break;
  }
  if (error.status === 0) return error.message;
  if (error.status === 401 || error.status === 403) return 'No tienes permiso para esta operación.';
  if (error.status === 429) return 'Hay demasiadas solicitudes. Intenta en unos segundos.';
  return 'El servicio no respondió bien. Intenta de nuevo.';
}
