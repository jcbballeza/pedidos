import { screen } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import type { EstadoPedido, Pedido } from '../api/tipos';
import { pedido } from '../pruebas/datos';
import { renderizar } from '../pruebas/renderizar';
import { servidor, URL_API } from '../pruebas/servidor';
import { DetallePedido } from './DetallePedido';

function servirPedido(...versiones: Pedido[]) {
  let lecturas = 0;
  servidor.use(http.get(`${URL_API}/pedidos/:id`, () => {
    const actual = versiones[Math.min(lecturas, versiones.length - 1)];
    lecturas++;
    return HttpResponse.json(actual);
  }));
  return () => lecturas;
}

describe('DetallePedido', () => {
  it('solo ofrece las transiciones válidas del estado actual', async () => {
    servirPedido(pedido({ estado: 'CREADO' }));
    renderizar(<DetallePedido id={pedido().id} />);

    await screen.findByRole('heading', { name: /Pedido #6f1c1f0e/ });
    const botones = screen.getAllByRole('button').map((b) => b.textContent);
    expect(botones).toEqual(['Confirmado', 'Cancelado']);
    expect(screen.queryByRole('button', { name: 'Entregado' })).not.toBeInTheDocument();
  });

  it('un estado final no ofrece cambios', async () => {
    servirPedido(pedido({ estado: 'ENTREGADO' }));
    renderizar(<DetallePedido id={pedido().id} />);
    expect(await screen.findByText('El pedido está en un estado final.')).toBeInTheDocument();
    expect(screen.queryAllByRole('button')).toHaveLength(0);
  });

  it('manda la versión en If-Match y muestra el pedido actualizado', async () => {
    servirPedido(pedido(), pedido({ estado: 'CONFIRMADO', version: 2 }));
    let ifMatch: string | null = null;
    servidor.use(http.patch(`${URL_API}/pedidos/:id/estado`, async ({ request }) => {
      ifMatch = request.headers.get('If-Match');
      const { estado } = (await request.json()) as { estado: EstadoPedido };
      return HttpResponse.json(pedido({ estado, version: 2 }));
    }));
    const { usuario } = renderizar(<DetallePedido id={pedido().id} />);

    await usuario.click(await screen.findByRole('button', { name: 'Confirmado' }));

    expect(await screen.findByText('versión 2')).toBeInTheDocument();
    expect(ifMatch).toBe('"1"');
  });

  it('un 409 explica el conflicto y recarga el pedido', async () => {
    const lecturas = servirPedido(pedido(), pedido({ estado: 'CANCELADO', version: 2 }));
    servidor.use(http.patch(`${URL_API}/pedidos/:id/estado`, () =>
      HttpResponse.json({ type: 'urn:pedidos:error:CONFLICTO_DE_VERSION', title: 'Conflict', status: 409, codigo: 'CONFLICTO_DE_VERSION', versionActual: 2 }, { status: 409 })));
    const { usuario } = renderizar(<DetallePedido id={pedido().id} />);

    await usuario.click(await screen.findByRole('button', { name: 'Confirmado' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Otra persona cambió este pedido (ahora va en la versión 2)');
    expect(await screen.findByText('versión 2')).toBeInTheDocument();
    expect(screen.getByText('El pedido está en un estado final.')).toBeInTheDocument();
    expect(lecturas()).toBeGreaterThanOrEqual(2);
  });

  it('un doble clic manda un solo cambio de estado', async () => {
    servirPedido(pedido(), pedido({ estado: 'CONFIRMADO', version: 2 }));
    let cambios = 0;
    servidor.use(http.patch(`${URL_API}/pedidos/:id/estado`, async () => {
      cambios++;
      await delay(50);
      return HttpResponse.json(pedido({ estado: 'CONFIRMADO', version: 2 }));
    }));
    const { usuario } = renderizar(<DetallePedido id={pedido().id} />);

    const boton = await screen.findByRole('button', { name: 'Confirmado' });
    await usuario.dblClick(boton);

    expect(await screen.findByText('versión 2')).toBeInTheDocument();
    expect(cambios).toBe(1);
  });
});
