import type { EstadoPedido, Pedido } from '../api/tipos';
import { useCambiarEstado, usePedido } from './consultas';
import { mensajeDeError } from './mensajes';
import { etiqueta, transicionesValidas } from './transiciones';

export function DetallePedido({ id }: { id: string | null }) {
  const consulta = usePedido(id);

  if (id === null) return <section className="tarjeta vacio">Selecciona un pedido para ver su detalle.</section>;
  if (consulta.isPending) return <section className="tarjeta" role="status">Cargando pedido…</section>;
  if (consulta.isError) return <section className="tarjeta aviso" role="alert">{mensajeDeError(consulta.error)}</section>;
  return <Detalle pedido={consulta.data} />;
}

function Detalle({ pedido }: { pedido: Pedido }) {
  const cambio = useCambiarEstado(pedido);
  const siguientes = transicionesValidas(pedido.estado);

  function mover(estado: EstadoPedido) {
    if (cambio.isPending) return;
    cambio.mutate(estado);
  }

  return (
    <section className="tarjeta" aria-labelledby="titulo-detalle">
      <h2 id="titulo-detalle">Pedido #{pedido.id.slice(0, 8)}</h2>
      <p>
        <span className={`insignia ${pedido.estado}`}>{etiqueta(pedido.estado)}</span>{' '}
        <span className="meta">versión {pedido.version}</span>
      </p>
      <dl className="datos">
        <dt>Cliente</dt><dd>{pedido.clienteId}</dd>
        <dt>Tienda</dt><dd>{pedido.tiendaId}</dd>
        <dt>Total</dt><dd>${pedido.total.monto} {pedido.total.moneda}</dd>
      </dl>

      <table>
        <thead><tr><th>SKU</th><th>Cantidad</th><th>Subtotal</th></tr></thead>
        <tbody>
          {pedido.lineas.map((l, i) => (
            <tr key={`${l.sku}-${i}`}><td>{l.sku}</td><td>{l.cantidad}</td><td>${l.subtotal.monto}</td></tr>
          ))}
        </tbody>
      </table>

      <h3>Cambiar estado</h3>
      {siguientes.length === 0 ? (
        <p className="meta">El pedido está en un estado final.</p>
      ) : (
        <div className="acciones">
          {siguientes.map((s) => (
            <button
              key={s}
              type="button"
              className={s === 'CANCELADO' ? 'secundario' : ''}
              disabled={cambio.isPending}
              onClick={() => mover(s)}
            >
              {cambio.isPending && cambio.variables === s ? 'Guardando…' : etiqueta(s)}
            </button>
          ))}
        </div>
      )}
      {cambio.isError && <p role="alert" className="error">{mensajeDeError(cambio.error)}</p>}

      <h3>Historial</h3>
      <ol className="historial">
        {pedido.historial.map((h) => (
          <li key={h.version}>{etiqueta(h.estado)} · v{h.version} · {new Date(h.en).toLocaleString('es-MX')}</li>
        ))}
      </ol>
    </section>
  );
}
