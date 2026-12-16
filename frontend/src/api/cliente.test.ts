import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { servidor, URL_API } from '../pruebas/servidor';
import { crearCliente, ErrorDeApi } from './cliente';

const api = crearCliente({ urlBase: URL_API, apiKey: 'llave-de-prueba' });

describe('cliente de la API', () => {
  it('manda If-Match con la versión y la api key', async () => {
    let encabezados: Headers | undefined;
    servidor.use(http.patch(`${URL_API}/pedidos/:id/estado`, ({ request }) => {
      encabezados = request.headers;
      return HttpResponse.json({});
    }));
    await api.cambiarEstado('p-1', 'CONFIRMADO', 3);
    expect(encabezados?.get('If-Match')).toBe('"3"');
    expect(encabezados?.get('x-api-key')).toBe('llave-de-prueba');
  });

  it('convierte un problem+json en ErrorDeApi con código y versión actual', async () => {
    servidor.use(http.patch(`${URL_API}/pedidos/:id/estado`, () =>
      HttpResponse.json({ type: 'urn:pedidos:error:CONFLICTO_DE_VERSION', title: 'Conflict', status: 409, codigo: 'CONFLICTO_DE_VERSION', versionActual: 4 }, { status: 409 })));
    const error = await api.cambiarEstado('p-1', 'CONFIRMADO', 3).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ErrorDeApi);
    expect(error).toMatchObject({ status: 409, codigo: 'CONFLICTO_DE_VERSION', versionActual: 4 });
  });

  it('una falla de red es un ErrorDeApi con estado 0', async () => {
    servidor.use(http.get(`${URL_API}/pedidos/:id`, () => HttpResponse.error()));
    await expect(api.obtener('p-1')).rejects.toMatchObject({ status: 0 });
  });

  it('no manda filtros vacíos en la lista', async () => {
    let url: URL | undefined;
    servidor.use(http.get(`${URL_API}/pedidos`, ({ request }) => {
      url = new URL(request.url);
      return HttpResponse.json({ elementos: [] });
    }));
    await api.listar({ tiendaId: 't-07', estado: undefined, limite: 20 });
    expect([...(url?.searchParams.keys() ?? [])]).toEqual(['tiendaId', 'limite']);
  });
});
