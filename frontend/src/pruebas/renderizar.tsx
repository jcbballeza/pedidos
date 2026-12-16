import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactElement } from 'react';
import { crearCliente } from '../api/cliente';
import { ProveedorDeApi } from '../api/contexto';
import { URL_API } from './servidor';

export function renderizar(ui: ReactElement) {
  const consultas = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 0 }, mutations: { retry: false } } });
  const usuario = userEvent.setup();
  const resultado = render(
    <ProveedorDeApi cliente={crearCliente({ urlBase: URL_API })}>
      <QueryClientProvider client={consultas}>{ui}</QueryClientProvider>
    </ProveedorDeApi>,
  );
  return { ...resultado, usuario, consultas };
}
