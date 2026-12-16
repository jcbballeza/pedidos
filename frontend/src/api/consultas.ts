import { QueryClient } from '@tanstack/react-query';
import { ErrorDeApi } from './cliente';

export function esReintentable(error: unknown): boolean {
  return !(error instanceof ErrorDeApi) || error.status === 0 || error.status >= 500;
}

export function crearClienteDeConsultas(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 10_000,
        retry: (intentos, error) => intentos < 2 && esReintentable(error),
      },
      mutations: { retry: false },
    },
  });
}
