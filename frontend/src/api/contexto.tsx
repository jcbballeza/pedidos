import { createContext, useContext, type ReactNode } from 'react';
import type { ClienteDePedidos } from './cliente';

const Contexto = createContext<ClienteDePedidos | null>(null);

export function ProveedorDeApi({ cliente, children }: { cliente: ClienteDePedidos; children: ReactNode }) {
  return <Contexto.Provider value={cliente}>{children}</Contexto.Provider>;
}

export function useApi(): ClienteDePedidos {
  const cliente = useContext(Contexto);
  if (!cliente) throw new Error('useApi requiere ProveedorDeApi');
  return cliente;
}
