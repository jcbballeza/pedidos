import type { EstadoPedido, Pedido } from '../api/tipos';

export function pedido(cambios: Partial<Pedido> & { estado?: EstadoPedido } = {}): Pedido {
  return {
    id: '6f1c1f0e-1111-4c4c-9c9c-000000000001',
    clienteId: 'c-100',
    tiendaId: 't-07',
    estado: 'CREADO',
    version: 1,
    lineas: [{ sku: 'A1', cantidad: 2, precioUnitario: { monto: '349.50', moneda: 'MXN' }, subtotal: { monto: '699.00', moneda: 'MXN' } }],
    total: { monto: '699.00', moneda: 'MXN' },
    historial: [{ estado: 'CREADO', version: 1, en: '2026-12-15T10:00:00Z' }],
    creadoEn: '2026-12-15T10:00:00Z',
    actualizadoEn: '2026-12-15T10:00:00Z',
    ...cambios,
  };
}
