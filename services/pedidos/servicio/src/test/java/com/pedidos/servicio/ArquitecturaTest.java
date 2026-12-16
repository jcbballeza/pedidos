package com.pedidos.servicio;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "com.pedidos", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaTest {
  @ArchTest
  static final ArchRule el_dominio_no_depende_de_frameworks = noClasses()
      .that().resideInAPackage("com.pedidos.dominio..")
      .should().dependOnClassesThat().resideInAnyPackage(
          "org.springframework..", "com.mongodb..", "org.bson..", "com.google..", "jakarta..", "com.fasterxml..")
      .because("el dominio es Java puro");

  @ArchTest
  static final ArchRule la_aplicacion_no_depende_de_frameworks = noClasses()
      .that().resideInAPackage("com.pedidos.aplicacion..")
      .should().dependOnClassesThat().resideInAnyPackage(
          "org.springframework..", "com.mongodb..", "org.bson..", "com.google..", "jakarta..", "com.fasterxml..");

  @ArchTest
  static final ArchRule hexagono = onionArchitecture()
      .domainModels("com.pedidos.dominio..")
      .applicationServices("com.pedidos.aplicacion..")
      .adapter("rest", "com.pedidos.servicio.adaptador.entrada.rest..")
      .adapter("mongo", "com.pedidos.servicio.adaptador.salida.mongo..")
      .adapter("pubsub", "com.pedidos.servicio.adaptador.salida.pubsub..")
      .withOptionalLayers(true)
      .ignoreDependency(resideInAnyPackage("com.pedidos.servicio.config..", "com.pedidos.servicio.adaptador.mensajeria.."),
          DescribedPredicate.alwaysTrue());

  @ArchTest
  static final ArchRule los_adaptadores_de_entrada_no_usan_los_de_salida = noClasses()
      .that().resideInAPackage("com.pedidos.servicio.adaptador.entrada..")
      .should().dependOnClassesThat().resideInAPackage("com.pedidos.servicio.adaptador.salida..");

  @ArchTest
  static final ArchRule sin_controladores_mvc_fuera_de_rest = noClasses()
      .that().resideOutsideOfPackage("com.pedidos.servicio.adaptador.entrada.rest..")
      .should().beAnnotatedWith("org.springframework.web.bind.annotation.RestController");
}
