package com.pedidos.pos.config;

import com.pedidos.pos.aplicacion.RegistroDeEventos;
import com.pedidos.pos.aplicacion.SincronizarEstadoConPos;
import com.pedidos.pos.aplicacion.SistemaPos;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class CasosDeUsoConfig {
  @Bean
  Clock reloj() {
    return Clock.systemUTC();
  }

  @Bean
  SincronizarEstadoConPos sincronizarEstadoConPos(RegistroDeEventos registro, SistemaPos pos) {
    return new SincronizarEstadoConPos(registro, pos);
  }

  @Bean
  MongoTransactionManager mongoTransactionManager(MongoDatabaseFactory fabrica) {
    return new MongoTransactionManager(fabrica);
  }

  @Bean
  TransactionTemplate transactionTemplate(MongoTransactionManager tm) {
    return new TransactionTemplate(tm);
  }
}
