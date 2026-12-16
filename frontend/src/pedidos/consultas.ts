import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useApi } from '../api/contexto';
import type { EstadoPedido, FiltrosDeLista, NuevoPedido, Pedido } from '../api/tipos';

export const TAMANO_DE_PAGINA = 20;

export const claves = {
  todas: ['pedidos'] as const,
  listas: () => [...claves.todas, 'lista'] as const,
  lista: (filtros: FiltrosDeLista) => [...claves.listas(), filtros] as const,
  detalle: (id: string) => [...claves.todas, 'detalle', id] as const,
};

export function usePedidos(filtros: FiltrosDeLista) {
  const api = useApi();
  return useInfiniteQuery({
    queryKey: claves.lista(filtros),
    queryFn: ({ pageParam }) => api.listar({ ...filtros, limite: TAMANO_DE_PAGINA, cursor: pageParam }),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (ultima) => ultima.siguiente,
  });
}

export function usePedido(id: string | null) {
  const api = useApi();
  return useQuery({
    queryKey: claves.detalle(id ?? ''),
    queryFn: () => api.obtener(id as string),
    enabled: id !== null,
  });
}

export function useCambiarEstado(pedido: Pedido) {
  const api = useApi();
  const cliente = useQueryClient();
  return useMutation({
    mutationKey: ['cambiar-estado', pedido.id],
    mutationFn: (estado: EstadoPedido) => api.cambiarEstado(pedido.id, estado, pedido.version),
    onSuccess: (actualizado) => {
      cliente.setQueryData(claves.detalle(actualizado.id), actualizado);
    },
    onSettled: () => cliente.invalidateQueries({ queryKey: claves.todas }),
  });
}

export function useCrearPedido() {
  const api = useApi();
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: ({ pedido, llave }: { pedido: NuevoPedido; llave: string }) => api.crear(pedido, llave),
    onSuccess: () => cliente.invalidateQueries({ queryKey: claves.listas() }),
  });
}
