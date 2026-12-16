import { useState, type FormEvent } from 'react';
import type { EstadoPedido, FiltrosDeLista } from '../api/tipos';
import { usePedidos } from './consultas';
import { mensajeDeError } from './mensajes';
import { ESTADOS, etiqueta } from './transiciones';

interface Props {
  seleccionado: string | null;
  alSeleccionar: (id: string) => void;
}

export function ListaPedidos({ seleccionado, alSeleccionar }: Props) {
  const [filtros, setFiltros] = useState<FiltrosDeLista>({});
  const [tienda, setTienda] = useState('');
  const consulta = usePedidos(filtros);
  const pedidos = consulta.data?.pages.flatMap((p) => p.elementos) ?? [];

  function aplicar(e: FormEvent) {
    e.preventDefault();
    setFiltros((f) => ({ ...f, tiendaId: tienda.trim() || undefined }));
  }

  function cambiarEstado(valor: string) {
    setFiltros((f) => ({ ...f, estado: (valor || undefined) as EstadoPedido | undefined }));
  }

  return (
    <section className="tarjeta" aria-labelledby="titulo-lista">
      <h2 id="titulo-lista">Pedidos</h2>
      <form className="filtros" onSubmit={aplicar} role="search">
        <label>
          Tienda
          <input value={tienda} onChange={(e) => setTienda(e.target.value)} placeholder="t-07" />
        </label>
        <label>
          Estado
          <select value={filtros.estado ?? ''} onChange={(e) => cambiarEstado(e.target.value)}>
            <option value="">Todos</option>
            {ESTADOS.map((s) => (
              <option key={s} value={s}>{etiqueta(s)}</option>
            ))}
          </select>
        </label>
        <button type="submit" className="secundario">Filtrar</button>
      </form>

      {consulta.isPending && <p role="status">Cargando pedidos…</p>}
      {consulta.isError && (
        <div role="alert" className="aviso">
          {mensajeDeError(consulta.error)}{' '}
          <button type="button" className="enlace" onClick={() => consulta.refetch()}>Reintentar</button>
        </div>
      )}
      {consulta.isSuccess && pedidos.length === 0 && <p className="vacio">No hay pedidos con esos filtros.</p>}

      <ul className="pedidos">
        {pedidos.map((p) => (
          <li key={p.id}>
            <button
              type="button"
              className={`fila${p.id === seleccionado ? ' activa' : ''}`}
              aria-current={p.id === seleccionado}
              onClick={() => alSeleccionar(p.id)}
            >
              <strong>#{p.id.slice(0, 8)}</strong>
              <span className={`insignia ${p.estado}`}>{etiqueta(p.estado)}</span>
              <span className="meta">Tienda {p.tiendaId} · ${p.total.monto} {p.total.moneda}</span>
            </button>
          </li>
        ))}
      </ul>

      {consulta.hasNextPage && (
        <button type="button" className="secundario" disabled={consulta.isFetchingNextPage} onClick={() => consulta.fetchNextPage()}>
          {consulta.isFetchingNextPage ? 'Cargando…' : 'Cargar más'}
        </button>
      )}
    </section>
  );
}
