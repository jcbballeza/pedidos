package com.pedidos.dominio.pedido;

import com.pedidos.dominio.comun.DatoInvalido;
import com.pedidos.dominio.comun.Validar;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

public record Dinero(BigDecimal monto, Currency moneda) {
  public Dinero {
    Validar.presente(monto, "monto");
    Validar.presente(moneda, "moneda");
    if (monto.signum() < 0) throw new DatoInvalido("el monto no puede ser negativo");
    if (monto.scale() > 2) throw new DatoInvalido("el monto admite máximo 2 decimales");
    monto = monto.setScale(2, RoundingMode.UNNECESSARY);
  }

  public static Dinero de(String monto, String moneda) {
    try {
      return new Dinero(new BigDecimal(Validar.presente(monto, "monto")), Currency.getInstance(moneda));
    } catch (NumberFormatException e) {
      throw new DatoInvalido("monto inválido");
    } catch (IllegalArgumentException | NullPointerException e) {
      throw new DatoInvalido("moneda inválida");
    }
  }

  public static Dinero cero(Currency moneda) {
    return new Dinero(BigDecimal.ZERO, moneda);
  }

  public Dinero sumar(Dinero otro) {
    mismaMoneda(otro);
    return new Dinero(monto.add(otro.monto), moneda);
  }

  public Dinero por(int factor) {
    return new Dinero(monto.multiply(BigDecimal.valueOf(factor)), moneda);
  }

  private void mismaMoneda(Dinero otro) {
    if (!moneda.equals(otro.moneda)) throw new DatoInvalido("no se pueden mezclar monedas");
  }
}
