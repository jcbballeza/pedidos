package com.pedidos.servicio.adaptador.salida.pubsub;

import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.GrpcTransportChannel;
import com.google.api.gax.rpc.FixedTransportChannelProvider;
import com.google.cloud.ServiceOptions;
import com.google.cloud.pubsub.v1.Publisher;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import com.google.pubsub.v1.TopicName;
import com.pedidos.servicio.config.PropiedadesPedidos;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "pedidos.relay", name = "habilitado", havingValue = "true")
public class PublicadorPubSub {
  private final Publisher publisher;
  private final ManagedChannel canalEmulador;

  public PublicadorPubSub(PropiedadesPedidos props) throws IOException {
    var cfg = props.pubsub();
    var proyecto = cfg.proyecto() == null || cfg.proyecto().isBlank() ? ServiceOptions.getDefaultProjectId() : cfg.proyecto();
    var builder = Publisher.newBuilder(TopicName.of(proyecto, cfg.topico())).setEnableMessageOrdering(true);
    if (cfg.emulador() != null && !cfg.emulador().isBlank()) {
      canalEmulador = ManagedChannelBuilder.forTarget(cfg.emulador()).usePlaintext().build();
      builder.setChannelProvider(FixedTransportChannelProvider.create(GrpcTransportChannel.create(canalEmulador)))
          .setCredentialsProvider(NoCredentialsProvider.create());
    } else {
      canalEmulador = null;
    }
    this.publisher = builder.build();
  }

  public String publicar(String payload, String pedidoId, Map<String, String> atributos) throws Exception {
    var mensaje = PubsubMessage.newBuilder()
        .setData(ByteString.copyFromUtf8(payload))
        .setOrderingKey(pedidoId)
        .putAllAttributes(atributos)
        .build();
    try {
      return publisher.publish(mensaje).get(30, TimeUnit.SECONDS);
    } catch (Exception e) {
      publisher.resumePublish(pedidoId);
      throw e;
    }
  }

  @PreDestroy
  void cerrar() throws InterruptedException {
    publisher.shutdown();
    publisher.awaitTermination(30, TimeUnit.SECONDS);
    if (canalEmulador != null) canalEmulador.shutdownNow();
  }
}
