import { describe, expect, it } from 'vitest';
import { ESTADOS, etiqueta, transicionesValidas } from './transiciones';

describe('transiciones', () => {
  it('siguen la máquina de estados del servicio', () => {
    expect(transicionesValidas('CREADO')).toEqual(['CONFIRMADO', 'CANCELADO']);
    expect(transicionesValidas('CONFIRMADO')).toEqual(['EN_PREPARACION', 'CANCELADO']);
    expect(transicionesValidas('EN_PREPARACION')).toEqual(['LISTO', 'CANCELADO']);
    expect(transicionesValidas('LISTO')).toEqual(['ENTREGADO']);
  });

  it('no permite salir de un estado final', () => {
    expect(transicionesValidas('ENTREGADO')).toEqual([]);
    expect(transicionesValidas('CANCELADO')).toEqual([]);
  });

  it('nunca ofrece saltar de CREADO a ENTREGADO', () => {
    expect(transicionesValidas('CREADO')).not.toContain('ENTREGADO');
  });

  it('cubre todos los estados con una etiqueta legible', () => {
    expect(ESTADOS.map(etiqueta)).toEqual(['Creado', 'Confirmado', 'En preparacion', 'Listo', 'Entregado', 'Cancelado']);
  });
});
