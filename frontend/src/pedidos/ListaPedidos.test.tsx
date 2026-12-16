import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { pedido } from '../pruebas/datos';
import { renderizar } from '../pruebas/renderizar';
import { servidor, URL_API } from '../pruebas/servidor';
import { ListaPedidos } from './ListaPedidos';

describe('ListaPedidos', () => {
  it('muestra la carga y luego pagina con el cursor del servidor', async () => {
    const solicitudes: URL[] = [];
    servidor.use(http.get(`${URL_API}/pedidos`, ({ request }) => {
      const url = new URL(request.url);
      solicitudes.push(url);
      return url.searchParams.get('cursor') === 'pagina-2'
        ? HttpResponse.json({ elementos: [pedido({ id: 'bbbbbbbb-0000-0000-0000-000000000002' })] })
        : HttpResponse.json({ elementos: [pedido({ id: 'aaaaaaaa-0000-0000-0000-000000000001' })], siguiente: 'pagina-2' });
    }));
    const { usuario } = renderizar(<ListaPedidos seleccionado={null} alSeleccionar={vi.fn()} />);

    expect(screen.getByRole('status')).toHaveTextContent('Cargando pedidos');
    expect(await screen.findByText('#aaaaaaaa')).toBeInTheDocument();

    await usuario.click(screen.getByRole('button', { name: 'Cargar más' }));

    expect(await screen.findByText('#bbbbbbbb')).toBeInTheDocument();
    expect(screen.getByText('#aaaaaaaa')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument();
    expect(solicitudes.map((u) => u.searchParams.get('cursor'))).toEqual([null, 'pagina-2']);
  });

  it('filtra por tienda y estado', async () => {
    const solicitudes: URL[] = [];
    servidor.use(http.get(`${URL_API}/pedidos`, ({ request }) => {
      solicitudes.push(new URL(request.url));
      return HttpResponse.json({ elementos: [] });
    }));
    const { usuario } = renderizar(<ListaPedidos seleccionado={null} alSeleccionar={vi.fn()} />);
    await screen.findByText('No hay pedidos con esos filtros.');

    await usuario.selectOptions(screen.getByLabelText('Estado'), 'LISTO');
    await usuario.type(screen.getByLabelText('Tienda'), 't-99');
    await usuario.click(screen.getByRole('button', { name: 'Filtrar' }));

    await vi.waitFor(() => {
      const ultima = solicitudes.at(-1);
      expect(ultima?.searchParams.get('estado')).toBe('LISTO');
      expect(ultima?.searchParams.get('tiendaId')).toBe('t-99');
    });
  });

  it('muestra el error y permite reintentar', async () => {
    let intentos = 0;
    servidor.use(http.get(`${URL_API}/pedidos`, () => {
      intentos++;
      return intentos === 1
        ? HttpResponse.json({ status: 503, title: 'Service Unavailable', codigo: 'ERROR_INTERNO' }, { status: 503 })
        : HttpResponse.json({ elementos: [pedido()] });
    }));
    const { usuario } = renderizar(<ListaPedidos seleccionado={null} alSeleccionar={vi.fn()} />);

    const alerta = await screen.findByRole('alert');
    await usuario.click(within(alerta).getByRole('button', { name: 'Reintentar' }));

    expect(await screen.findByText('#6f1c1f0e')).toBeInTheDocument();
  });

  it('avisa qué pedido se seleccionó', async () => {
    servidor.use(http.get(`${URL_API}/pedidos`, () => HttpResponse.json({ elementos: [pedido()] })));
    const alSeleccionar = vi.fn();
    const { usuario } = renderizar(<ListaPedidos seleccionado={null} alSeleccionar={alSeleccionar} />);
    await usuario.click(await screen.findByRole('button', { name: /6f1c1f0e/ }));
    expect(alSeleccionar).toHaveBeenCalledWith(pedido().id);
  });
});
