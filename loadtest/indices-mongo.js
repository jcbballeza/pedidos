const db2 = db.getSiblingDB('exp');
db2.pedidos.drop();
const estados = ['CREADO','CONFIRMADO','EN_PREPARACION','LISTO','ENTREGADO','CANCELADO'];
let docs = [];
const base = new Date('2026-11-01T00:00:00Z').getTime();
for (let i = 0; i < 200000; i++) {
  docs.push({ _id: 'p-' + String(i).padStart(8, '0'), tiendaId: 't-' + (i % 50), estado: estados[i % 6], clienteId: 'c-' + (i % 1000), creadoEn: new Date(base + i * 1000), total: NumberDecimal('100.00'), lineas: [{sku:'A1',cantidad:1}] });
  if (docs.length === 10000) { db2.pedidos.insertMany(docs); docs = []; }
}
function medir(etiqueta, filtro, orden) {
  const r = db2.pedidos.find(filtro).sort(orden || { creadoEn: -1, _id: -1 }).limit(21).explain('executionStats');
  const s = r.executionStats;
  const plan = JSON.stringify(r.queryPlanner.winningPlan);
  print(etiqueta.padEnd(48), 'ms=' + s.executionTimeMillis, 'docsExaminados=' + s.totalDocsExamined, 'llaves=' + s.totalKeysExamined, plan.includes('SORT"') || plan.includes('"stage":"SORT"') ? 'SORT_EN_MEMORIA' : 'sin_sort', plan.includes('COLLSCAN') ? 'COLLSCAN' : 'IXSCAN');
}
const consultas = [['sin filtros', {}], ['estado=CONFIRMADO', { estado: 'CONFIRMADO' }], ['tienda=t-7', { tiendaId: 't-7' }], ['tienda=t-7 y estado=LISTO', { tiendaId: 't-7', estado: 'LISTO' }]];
db2.pedidos.createIndex({ tiendaId: 1, creadoEn: -1 }, { name: 'tienda_creado' });
db2.pedidos.createIndex({ tiendaId: 1, estado: 1, creadoEn: -1 }, { name: 'tienda_estado_creado' });
db2.pedidos.createIndex({ clienteId: 1, creadoEn: -1 }, { name: 'cliente_creado' });
print('--- índices y orden anteriores');
consultas.forEach(([e, f]) => medir(e, f, { creadoEn: -1 }));
db2.pedidos.dropIndex('tienda_creado'); db2.pedidos.dropIndex('tienda_estado_creado');
db2.pedidos.createIndex({ creadoEn: -1, _id: -1 }, { name: 'creado_id' });
db2.pedidos.createIndex({ tiendaId: 1, creadoEn: -1, _id: -1 }, { name: 'tienda_creado_id' });
db2.pedidos.createIndex({ tiendaId: 1, estado: 1, creadoEn: -1, _id: -1 }, { name: 'tienda_estado_creado_id' });
db2.pedidos.createIndex({ estado: 1, creadoEn: -1, _id: -1 }, { name: 'estado_creado_id' });
print('--- índices nuevos');
consultas.forEach(([e, f]) => medir(e, f));
