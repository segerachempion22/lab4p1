package model;

import lombok.Getter;
import lombok.Builder;
import lombok.ToString;
import java.math.BigDecimal;

@Getter
@ToString
public final class ProtectiveGear {
  private final String name;
  private BigDecimal hourlyPrice;

  @Builder
  public ProtectiveGear(String name, BigDecimal hourlyPrice) {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("Название экипировки не должно быть пустым");
    }
    this.name = name.strip();
    setHourlyPrice(hourlyPrice);
  }

  public void setHourlyPrice(BigDecimal hourlyPrice) {
    if (hourlyPrice == null || hourlyPrice.signum() < 0) {
      throw new IllegalArgumentException("Стоимость экипировки не может быть отрицательной");
    }
    this.hourlyPrice = hourlyPrice;
  }
}
