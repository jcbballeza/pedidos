package com.pedidos.servicio;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.containers.PubSubEmulatorContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest
public abstract class ContenedoresIT {
  static final MongoDBContainer MONGO = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));
  static final PubSubEmulatorContainer PUBSUB = new PubSubEmulatorContainer(
      DockerImageName.parse("gcr.io/google.com/cloudsdktool/google-cloud-cli:emulators"));
  static final String PROYECTO = "proyecto-de-prueba";

  static {
    MONGO.start();
    PUBSUB.start();
  }

  @DynamicPropertySource
  static void propiedades(DynamicPropertyRegistry r) {
    r.add("spring.data.mongodb.uri", () -> MONGO.getReplicaSetUrl("pedidos"));
    r.add("pedidos.pubsub.emulador", PUBSUB::getEmulatorEndpoint);
    r.add("pedidos.pubsub.proyecto", () -> PROYECTO);
  }
}
