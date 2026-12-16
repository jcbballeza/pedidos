import express from 'express';
import { MongoClient } from 'mongodb';

const client = new MongoClient(process.env.MONGO_URI);
await client.connect();
const processed = client.db('notifications').collection('processed_events');
await processed.createIndex({ createdAt: 1 }, { expireAfterSeconds: 7 * 86400 });

const log = (message, e, extra = {}, severity = 'INFO') =>
  console.log(JSON.stringify({ severity, message, eventoId: e?.eventoId, pedidoId: e?.pedidoId, ...extra }));

const TEMPLATES = {
  CREADO: { channel: 'email', text: 'Recibimos tu pedido' },
  CONFIRMADO: { channel: 'push', text: 'Tu pedido fue confirmado' },
  LISTO: { channel: 'sms', text: 'Tu pedido está listo para recoger' },
  ENTREGADO: { channel: 'push', text: 'Tu pedido fue entregado' },
  CANCELADO: { channel: 'email', text: 'Tu pedido fue cancelado' },
};

const estadoDe = (event) => event.datos?.estadoNuevo ?? event.datos?.estado;

async function notify(event) {
  const estado = estadoDe(event);
  const t = TEMPLATES[estado];
  if (!t) return log('sin notificación para este estado', event, { estado });
  log('notificación enviada', event, { channel: t.channel, estado, text: t.text });
}

const app = express();
app.use(express.json());

app.post('/pubsub', async (req, res) => {
  let event;
  try {
    event = JSON.parse(Buffer.from(req.body.message.data, 'base64').toString());
    if (typeof event.eventoId !== 'string') {
      log('mensaje fuera de contrato', event, {}, 'WARNING');
      return res.sendStatus(400);
    }
    const first = await processed.updateOne(
      { _id: event.eventoId }, { $setOnInsert: { createdAt: new Date() } }, { upsert: true });
    if (!first.upsertedCount) {
      log('repetido, se ignora', event);
      return res.sendStatus(204);
    }
    try {
      await notify(event);
    } catch (err) {
      await processed.deleteOne({ _id: event.eventoId });
      throw err;
    }
    res.sendStatus(204);
  } catch (err) {
    log(`error: ${err.message}`, event, {}, 'ERROR');
    res.sendStatus(500);
  }
});

app.get('/health', (req, res) => res.json({ status: 'UP' }));
app.listen(process.env.PORT || 8080, () => log('notifications iniciado'));
