package com.pedidos.servicio.config;

import com.pedidos.aplicacion.puerto.salida.RepositorioDePedidos;
import com.pedidos.aplicacion.servicio.ServicioDePedidos;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
public class CasosDeUsoConfig {
  @Bean
  Clock reloj() {
    return Clock.systemUTC();
  }

  @Bean
  ServicioDePedidos servicioDePedidos(RepositorioDePedidos repositorio, Clock reloj) {
    return new ServicioDePedidos(repositorio, reloj);
  }

  @Bean
  MongoTransactionManager mongoTransactionManager(MongoDatabaseFactory fabrica) {
    return new MongoTransactionManager(fabrica);
  }

  @Bean
  TransactionTemplate transaccionMongo(MongoTransactionManager tm) {
    return new TransactionTemplate(tm);
  }
}
