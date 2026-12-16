import { screen } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { pedido } from '../pruebas/datos';
import { renderizar } from '../pruebas/renderizar';
import { servidor, URL_API } from '../pruebas/servidor';
import { NuevoPedido } from './NuevoPedido';

async function capturar(usuario: ReturnType<typeof renderizar>['usuario']) {
  await usuario.type(screen.getByLabelText('Cliente'), 'c-100');
  await usuario.type(screen.getByLabelText('Tienda'), 't-07');
  await usuario.type(screen.getByLabelText('SKU 1'), 'A1');
  await usuario.clear(screen.getByLabelText('Cantidad 1'));
  await usuario.type(screen.getByLabelText('Cantidad 1'), '2');
  await usuario.type(screen.getByLabelText('Precio 1'), '349.50');
}

describe('NuevoPedido', () => {
  it('un doble envío crea un solo pedido', async () => {
    const llaves: (string | null)[] = [];
    servidor.use(http.post(`${URL_API}/pedidos`, async ({ request }) => {
      llaves.push(request.headers.get('Idempotency-Key'));
      await delay(50);
      return HttpResponse.json(pedido(), { status: 201 });
    }));
    const alCrear = vi.fn();
    const { usuario } = renderizar(<NuevoPedido alCrear={alCrear} />);
    await capturar(usuario);

    const boton = screen.getByRole('button', { name: 'Crear pedido' });
    await usuario.dblClick(boton);

    expect(await screen.findByRole('status')).toHaveTextContent('Pedido #6f1c1f0e creado');
    expect(llaves).toHaveLength(1);
    expect(alCrear).toHaveBeenCalledTimes(1);
  });

  it('reintentar después de un error usa la misma Idempotency-Key y el siguiente pedido otra', async () => {
    const llaves: (string | null)[] = [];
    servidor.use(http.post(`${URL_API}/pedidos`, ({ request }) => {
      llaves.push(request.headers.get('Idempotency-Key'));
      return llaves.length === 1 ? HttpResponse.error() : HttpResponse.json(pedido(), { status: 201 });
    }));
    const { usuario } = renderizar(<NuevoPedido alCrear={vi.fn()} />);
    await capturar(usuario);

    await usuario.click(screen.getByRole('button', { name: 'Crear pedido' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('No hay conexión');
    await usuario.click(screen.getByRole('button', { name: 'Crear pedido' }));
    await screen.findByRole('status');

    await usuario.type(screen.getByLabelText('SKU 1'), 'B2');
    await usuario.type(screen.getByLabelText('Precio 1'), '10');
    await usuario.click(screen.getByRole('button', { name: 'Crear pedido' }));

    await vi.waitFor(() => expect(llaves).toHaveLength(3));
    expect(llaves[0]).toBe(llaves[1]);
    expect(llaves[2]).not.toBe(llaves[1]);
  });

  it('manda el cuerpo con el formato del contrato', async () => {
    let cuerpo: unknown;
    servidor.use(http.post(`${URL_API}/pedidos`, async ({ request }) => {
      cuerpo = await request.json();
      return HttpResponse.json(pedido(), { status: 201 });
    }));
    const { usuario } = renderizar(<NuevoPedido alCrear={vi.fn()} />);
    await capturar(usuario);
    await usuario.click(screen.getByRole('button', { name: 'Crear pedido' }));
    await screen.findByRole('status');
    expect(cuerpo).toEqual({ clienteId: 'c-100', tiendaId: 't-07', moneda: 'MXN', lineas: [{ sku: 'A1', cantidad: 2, precioUnitario: 349.5 }] });
  });
});
