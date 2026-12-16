import type { CodigoDeError, EstadoPedido, FiltrosDeLista, NuevoPedido, PaginaDePedidos, Pedido, Problema } from './tipos';

export class ErrorDeApi extends Error {
  readonly status: number;
  readonly codigo: CodigoDeError | undefined;
  readonly versionActual: number | undefined;

  constructor(status: number, problema: Partial<Problema> & { versionActual?: number }) {
    super(problema.detail ?? problema.title ?? `Error ${status}`);
    this.name = 'ErrorDeApi';
    this.status = status;
    this.codigo = problema.codigo;
    this.versionActual = problema.versionActual;
  }
}

export interface Configuracion {
  urlBase: string;
  apiKey?: string;
}

export function crearCliente({ urlBase, apiKey }: Configuracion) {
  async function llamar<T>(ruta: string, opciones: RequestInit = {}): Promise<T> {
    const encabezados = new Headers(opciones.headers);
    encabezados.set('Accept', 'application/json');
    if (opciones.body) encabezados.set('Content-Type', 'application/json');
    if (apiKey) encabezados.set('x-api-key', apiKey);

    let respuesta: Response;
    try {
      respuesta = await fetch(`${urlBase}${ruta}`, { ...opciones, headers: encabezados });
    } catch {
      throw new ErrorDeApi(0, { title: 'No hay conexión con el servicio de pedidos' });
    }
    const texto = await respuesta.text();
    const cuerpo: unknown = texto ? JSON.parse(texto) : {};
    if (!respuesta.ok) throw new ErrorDeApi(respuesta.status, cuerpo as Partial<Problema>);
    return cuerpo as T;
  }

  return {
    listar(filtros: FiltrosDeLista): Promise<PaginaDePedidos> {
      const parametros = new URLSearchParams();
      for (const [clave, valor] of Object.entries(filtros)) {
        if (valor !== undefined && valor !== '') parametros.set(clave, String(valor));
      }
      return llamar<PaginaDePedidos>(`/pedidos?${parametros}`);
    },
    obtener(id: string): Promise<Pedido> {
      return llamar<Pedido>(`/pedidos/${encodeURIComponent(id)}`);
    },
    crear(pedido: NuevoPedido, llaveDeIdempotencia: string): Promise<Pedido> {
      return llamar<Pedido>('/pedidos', {
        method: 'POST',
        headers: { 'Idempotency-Key': llaveDeIdempotencia },
        body: JSON.stringify(pedido),
      });
    },
    cambiarEstado(id: string, estado: EstadoPedido, version: number): Promise<Pedido> {
      return llamar<Pedido>(`/pedidos/${encodeURIComponent(id)}/estado`, {
        method: 'PATCH',
        headers: { 'If-Match': `"${version}"` },
        body: JSON.stringify({ estado }),
      });
    },
  };
}

export type ClienteDePedidos = ReturnType<typeof crearCliente>;
