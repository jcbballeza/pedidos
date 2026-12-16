package com.pedidos.pos;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "com.pedidos", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaTest {
  @ArchTest
  static final ArchRule nucleo_sin_frameworks = noClasses()
      .that().resideInAnyPackage("com.pedidos.pos.dominio..", "com.pedidos.pos.aplicacion..")
      .should().dependOnClassesThat().resideInAnyPackage(
          "org.springframework..", "com.mongodb..", "org.bson..", "com.fasterxml..", "jakarta..");

  @ArchTest
  static final ArchRule hexagono = onionArchitecture()
      .domainModels("com.pedidos.pos.dominio..")
      .applicationServices("com.pedidos.pos.aplicacion..")
      .adapter("push", "com.pedidos.pos.adaptador.entrada.push..")
      .adapter("mongo", "com.pedidos.pos.adaptador.salida.mongo..")
      .adapter("pos", "com.pedidos.pos.adaptador.salida.pos..")
      .withOptionalLayers(true)
      .ignoreDependency(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage("com.pedidos.pos.config.."),
          com.tngtech.archunit.base.DescribedPredicate.alwaysTrue());

  @ArchTest
  static final ArchRule contexto_acotado_independiente = noClasses()
      .that().resideInAPackage("com.pedidos.pos..")
      .should().dependOnClassesThat().resideInAnyPackage("com.pedidos.dominio..", "com.pedidos.aplicacion..", "com.pedidos.servicio..")
      .because("el POS es otro contexto acotado: solo conoce el contrato publicado");
}
