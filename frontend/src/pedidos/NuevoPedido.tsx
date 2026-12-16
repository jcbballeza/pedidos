import { useRef, useState, type FormEvent } from 'react';
import type { Pedido } from '../api/tipos';
import { useCrearPedido } from './consultas';
import { mensajeDeError } from './mensajes';

interface Linea {
  sku: string;
  cantidad: string;
  precio: string;
}

const LINEA_VACIA: Linea = { sku: '', cantidad: '1', precio: '' };

export function NuevoPedido({ alCrear }: { alCrear: (pedido: Pedido) => void }) {
  const [cliente, setCliente] = useState('');
  const [tienda, setTienda] = useState('');
  const [lineas, setLineas] = useState<Linea[]>([{ ...LINEA_VACIA }]);
  const llave = useRef(crypto.randomUUID());
  const creacion = useCrearPedido();

  const total = lineas.reduce((suma, l) => suma + (Number(l.cantidad) || 0) * (Number(l.precio) || 0), 0);

  function cambiarLinea(indice: number, campo: keyof Linea, valor: string) {
    setLineas((actuales) => actuales.map((l, i) => (i === indice ? { ...l, [campo]: valor } : l)));
  }

  function enviar(e: FormEvent) {
    e.preventDefault();
    if (creacion.isPending) return;
    const pedido = {
      clienteId: cliente.trim(),
      tiendaId: tienda.trim(),
      moneda: 'MXN',
      lineas: lineas.map((l) => ({ sku: l.sku.trim(), cantidad: Number(l.cantidad), precioUnitario: Number(l.precio) })),
    };
    creacion.mutate({ pedido, llave: llave.current }, {
      onSuccess: (creado) => {
        llave.current = crypto.randomUUID();
        setLineas([{ ...LINEA_VACIA }]);
        alCrear(creado);
      },
    });
  }

  return (
    <form className="tarjeta" onSubmit={enviar} aria-labelledby="titulo-nuevo">
      <h2 id="titulo-nuevo">Nuevo pedido</h2>
      <label>Cliente<input required pattern="[A-Za-z0-9_\-]{1,40}" value={cliente} onChange={(e) => setCliente(e.target.value)} placeholder="c-100" /></label>
      <label>Tienda<input required pattern="[A-Za-z0-9_\-]{1,20}" value={tienda} onChange={(e) => setTienda(e.target.value)} placeholder="t-07" /></label>
      <fieldset>
        <legend>Productos</legend>
        {lineas.map((l, i) => (
          <div className="linea" key={i}>
            <input required aria-label={`SKU ${i + 1}`} pattern="[A-Za-z0-9\-]{1,30}" value={l.sku} onChange={(e) => cambiarLinea(i, 'sku', e.target.value)} />
            <input required aria-label={`Cantidad ${i + 1}`} type="number" min="1" max="999" value={l.cantidad} onChange={(e) => cambiarLinea(i, 'cantidad', e.target.value)} />
            <input required aria-label={`Precio ${i + 1}`} type="number" min="0" step="0.01" value={l.precio} onChange={(e) => cambiarLinea(i, 'precio', e.target.value)} />
          </div>
        ))}
        <button type="button" className="enlace" onClick={() => setLineas((a) => [...a, { ...LINEA_VACIA }])}>+ Agregar producto</button>
      </fieldset>
      <p className="total">Total: ${total.toFixed(2)}</p>
      <button type="submit" disabled={creacion.isPending}>{creacion.isPending ? 'Enviando…' : 'Crear pedido'}</button>
      {creacion.isError && <p role="alert" className="error">{mensajeDeError(creacion.error)}</p>}
      {creacion.isSuccess && <p role="status" className="ok">Pedido #{creacion.data.id.slice(0, 8)} creado</p>}
    </form>
  );
}
