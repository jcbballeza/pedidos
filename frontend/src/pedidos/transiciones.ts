import type { EstadoPedido } from '../api/tipos';

export const ESTADOS: readonly EstadoPedido[] = ['CREADO', 'CONFIRMADO', 'EN_PREPARACION', 'LISTO', 'ENTREGADO', 'CANCELADO'];

const SIGUIENTES: Record<EstadoPedido, readonly EstadoPedido[]> = {
  CREADO: ['CONFIRMADO', 'CANCELADO'],
  CONFIRMADO: ['EN_PREPARACION', 'CANCELADO'],
  EN_PREPARACION: ['LISTO', 'CANCELADO'],
  LISTO: ['ENTREGADO'],
  ENTREGADO: [],
  CANCELADO: [],
};

export function transicionesValidas(estado: EstadoPedido): readonly EstadoPedido[] {
  return SIGUIENTES[estado];
}

export function etiqueta(estado: EstadoPedido): string {
  const texto = estado.replace('_', ' ').toLowerCase();
  return texto.charAt(0).toUpperCase() + texto.slice(1);
}
