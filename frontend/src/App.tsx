import { useState } from 'react';
import { DetallePedido } from './pedidos/DetallePedido';
import { ListaPedidos } from './pedidos/ListaPedidos';
import { NuevoPedido } from './pedidos/NuevoPedido';

export function App() {
  const [seleccionado, setSeleccionado] = useState<string | null>(null);
  return (
    <main>
      <h1>Operación de pedidos</h1>
      <div className="tablero">
        <NuevoPedido alCrear={(p) => setSeleccionado(p.id)} />
        <ListaPedidos seleccionado={seleccionado} alSeleccionar={setSeleccionado} />
        <DetallePedido id={seleccionado} />
      </div>
    </main>
  );
}
