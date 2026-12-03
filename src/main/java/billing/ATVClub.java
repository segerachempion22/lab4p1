package billing;

import exception.DuplicateSubscriptionException;
import exception.InsufficientFundsException;
import exception.InvalidEmailException;
import exception.PromoCodeExpiredException;
import exception.SubscriptionNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import model.ATV;
import repository.ATVRepository;
import servise.NotificationService;

@RequiredArgsConstructor
public final class ATVClub {
  private static final Pattern EMAIL = Pattern.compile(
      "[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");
  private static final Pattern PHONE = Pattern.compile("\\+7[0-9]{10}");

  @NonNull private final ATVRepository repository;
  @NonNull private final NotificationService emailService;
  @NonNull private final NotificationService smsService;

  private String normalizeEmail(String email) {
    if (email == null || !EMAIL.matcher(email).matches()) {
      throw new InvalidEmailException("Некорректный email: " + email);
    }
    return email.toLowerCase(Locale.ROOT);
  }

  public void registerRental(String email, String phone, ATV rental)
      throws DuplicateSubscriptionException {
    String key = normalizeEmail(email);
    if (phone == null || !PHONE.matcher(phone).matches()) {
      throw new IllegalArgumentException("Ожидается телефон в формате +7XXXXXXXXXX");
    }
    if (rental == null) {
      throw new IllegalArgumentException("Аренда не задана");
    }
    repository.save(key, phone, rental);
  }

  public ATV findRental(String email) throws SubscriptionNotFoundException {
    ATV rental = repository.findByEmail(normalizeEmail(email));
    if (rental == null) {
      throw new SubscriptionNotFoundException("Аренда для " + email + " не найдена");
    }
    return rental;
  }

  public void processPaymentByEmail(String email) throws SubscriptionNotFoundException,
      PromoCodeExpiredException, InsufficientFundsException {
    String key = normalizeEmail(email);
    ATV rental = findRental(key);
    BigDecimal price = rental.calculateBillingPrice();
    String phone = repository.contacts().get(key);
    if (!repository.debit(key, price)) {
      throw new InsufficientFundsException("Недостаточно средств у " + rental.getOwner());
    }
    String receipt = "Оплачена аренда: " + price + " руб.";
    emailService.sendNotification(receipt, key);
    smsService.sendNotification(receipt, phone);
  }

  public List<ATV> findVipClients(BigDecimal threshold) {
    if (threshold == null || threshold.signum() < 0) {
      throw new IllegalArgumentException("Порог должен быть неотрицательным");
    }
    return repository.findAll().stream()
        .filter(rental -> price(rental).compareTo(threshold) > 0)
        .toList();
  }

  public BigDecimal calculateTotalRevenue() {
    return repository.findAll().stream()
        .map(this::price)
        .reduce(new BigDecimal("0.00"), BigDecimal::add);
  }

  public long countByPlan(String tariff) {
    return repository.findAll().stream().filter(r -> r.getTariff().equalsIgnoreCase(tariff)).count();
  }

  public Map<String, List<ATV>> groupSubscriptionsByPlan() {
    return repository.findAll().stream().collect(Collectors.groupingBy(ATV::getTariff));
  }

  public int getRegisteredCount() {
    return repository.contacts().size();
  }

  private BigDecimal price(ATV rental) {
    try {
      return rental.calculateBillingPrice();
    } catch (PromoCodeExpiredException e) {
      throw new IllegalStateException("Невозможно рассчитать аренду: " + rental.getOwner(), e);
    }
  }
}
