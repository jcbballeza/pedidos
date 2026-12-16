package com.pedidos.servicio.adaptador.salida.mongo;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.pedidos.servicio.adaptador.salida.mongo.Colecciones.*;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoException;
import com.mongodb.MongoWriteException;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import com.pedidos.aplicacion.error.ConflictoDeVersion;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Filtro;
import com.pedidos.aplicacion.puerto.entrada.ConsultarPedidos.Pagina;
import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos;
import com.pedidos.dominio.evento.EventoDeDominio;
import com.pedidos.dominio.pedido.Pedido;
import com.pedidos.dominio.pedido.PedidoId;
import com.pedidos.servicio.adaptador.mensajeria.SerializadorDeEventos;
import com.pedidos.servicio.adaptador.mensajeria.Trazas;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class RepositorioMongo implements RepositorioDePedidos {
  private static final int INTENTOS = 3;
  private final MongoTemplate mongo;
  private final TransactionTemplate transaccion;
  private final SerializadorDeEventos serializador;
  private final Trazas trazas;

  public RepositorioMongo(MongoTemplate mongo, TransactionTemplate transaccion, SerializadorDeEventos serializador,
      Trazas trazas) {
    this.mongo = mongo;
    this.transaccion = transaccion;
    this.serializador = serializador;
    this.trazas = trazas;
  }

  @Override
  public Optional<Pedido> buscar(PedidoId id) {
    return Optional.ofNullable(mongo.getCollection(PEDIDOS).find(eq("_id", id.toString())).first())
        .map(MapeoPedido::aPedido);
  }

  @Override
  public Pagina listar(Filtro filtro) {
    var condiciones = new ArrayList<Bson>();
    filtro.tiendaId().ifPresent(t -> condiciones.add(eq("tiendaId", t.valor())));
    filtro.estado().ifPresent(e -> condiciones.add(eq("estado", e.name())));
    filtro.despuesDe().ifPresent(c -> {
      var creado = Date.from(c.creadoEn());
      condiciones.add(Filters.or(Filters.lt("creadoEn", creado),
          and(eq("creadoEn", creado), Filters.lt("_id", c.id().toString()))));
    });
    Bson consulta = condiciones.isEmpty() ? new Document() : and(condiciones);
    var encontrados = mongo.getCollection(PEDIDOS).find(consulta)
        .sort(Sorts.orderBy(Sorts.descending("creadoEn"), Sorts.descending("_id")))
        .limit(filtro.limite() + 1).map(MapeoPedido::aPedido).into(new ArrayList<>());
    return Pagina.de(encontrados, filtro.limite());
  }

  @Override
  public Optional<RegistroDeIdempotencia> buscarIdempotencia(String clave) {
    return Optional.ofNullable(mongo.getCollection(IDEMPOTENCIA).find(eq("_id", clave)).first())
        .map(d -> new RegistroDeIdempotencia(d.getString("_id"), d.getString("huella"), PedidoId.de(d.getString("pedidoId"))));
  }

  @Override
  public void guardarNuevo(Pedido pedido, List<EventoDeDominio> eventos, RegistroDeIdempotencia registro) {
    try {
      // Llave, pedido y eventos se guardan juntos o no se guarda nada.
      enTransaccion(() -> {
        mongo.insert(new Document("_id", registro.clave()).append("huella", registro.huella())
            .append("pedidoId", registro.pedidoId().toString()).append("creadoEn", new Date()), IDEMPOTENCIA);
        mongo.insert(MapeoPedido.aDocumento(pedido), PEDIDOS);
        insertarEnOutbox(eventos);
      });
    } catch (DuplicateKeyException e) {
      if (esLlaveDeIdempotencia(e)) throw new ClaveYaRegistrada(registro.clave());
      throw e;
    }
  }

  @Override
  public void guardarCambio(Pedido pedido, long versionEsperada, List<EventoDeDominio> eventos) {
    enTransaccion(() -> {
      // Si la versión no coincide, otro ya cambió el pedido.
      var resultado = mongo.getCollection(PEDIDOS).replaceOne(
          and(eq("_id", pedido.id().toString()), eq("version", versionEsperada)),
          MapeoPedido.aDocumento(pedido));
      if (resultado.getMatchedCount() == 0) {
        var actual = Optional.ofNullable(mongo.getCollection(PEDIDOS).find(eq("_id", pedido.id().toString())).first())
            .map(d -> ((Number) d.get("version")).longValue()).orElse(-1L);
        throw new ConflictoDeVersion(versionEsperada, actual);
      }
      insertarEnOutbox(eventos);
    });
  }

  private void enTransaccion(Runnable trabajo) {
    for (int intento = 1; ; intento++) {
      try {
        transaccion.executeWithoutResult(estado -> trabajo.run());
        return;
      } catch (RuntimeException e) {
        if (intento >= INTENTOS || !esTransitoria(e)) throw e;
      }
    }
  }

  private static boolean esTransitoria(Throwable e) {
    for (var c = e; c != null; c = c.getCause())
      if (c instanceof MongoException m && m.hasErrorLabel(MongoException.TRANSIENT_TRANSACTION_ERROR_LABEL)) return true;
    return false;
  }

  private void insertarEnOutbox(List<EventoDeDominio> eventos) {
    var ahora = new Date();
    var traza = new Document(trazas.contextoActual());
    for (var e : eventos) {
      mongo.insert(new Document("_id", e.eventoId().toString())
          .append("tipo", e.tipo())
          .append("pedidoId", e.pedidoId().toString())
          .append("version", e.version())
          .append("payload", serializador.aJson(e))
          .append("creadoEn", ahora)
          .append("traza", traza)
          .append("publicadoEn", null), OUTBOX);
    }
  }

  private static boolean esLlaveDeIdempotencia(DuplicateKeyException e) {
    return e.getCause() instanceof MongoWriteException w
        && w.getError().getCategory() == ErrorCategory.DUPLICATE_KEY
        && w.getError().getMessage().contains(IDEMPOTENCIA);
  }
}
