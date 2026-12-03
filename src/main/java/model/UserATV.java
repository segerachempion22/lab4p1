package model;

import lombok.Getter;
import lombok.Builder;
import lombok.ToString;
import java.math.BigDecimal;
import exception.PromoCodeExpiredException;

@Getter
@ToString(callSuper = true)
public final class UserATV extends ATV {
  public UserATV(String owner, BigDecimal basePrice, BigDecimal balance) {
    super(owner, basePrice, balance);
  }

  @Builder
  public UserATV(String owner, BigDecimal basePrice, String tariff, BigDecimal balance) {
    super(owner, basePrice, tariff, balance);
  }

  @Override
  public BigDecimal calculateBillingPrice() throws PromoCodeExpiredException {
    return round(applyPromos(priceWithGear()));
  }
}
