import type { components, operations } from './esquema';

export type Pedido = components['schemas']['Pedido'];
export type EstadoPedido = components['schemas']['EstadoPedido'];
export type NuevoPedido = components['schemas']['CrearPedido'];
export type Problema = components['schemas']['Problema'];
export type CodigoDeError = Problema['codigo'];
export type FiltrosDeLista = NonNullable<operations['listarPedidos']['parameters']['query']>;
export type PaginaDePedidos = operations['listarPedidos']['responses'][200]['content']['application/json'];
