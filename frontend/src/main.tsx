import { QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './App';
import { crearCliente } from './api/cliente';
import { crearClienteDeConsultas } from './api/consultas';
import { ProveedorDeApi } from './api/contexto';
import './index.css';

const api = crearCliente({ urlBase: import.meta.env.VITE_API_URL ?? '', apiKey: import.meta.env.VITE_API_KEY });

createRoot(document.getElementById('root') as HTMLElement).render(
  <StrictMode>
    <ProveedorDeApi cliente={api}>
      <QueryClientProvider client={crearClienteDeConsultas()}>
        <App />
      </QueryClientProvider>
    </ProveedorDeApi>
  </StrictMode>,
);
