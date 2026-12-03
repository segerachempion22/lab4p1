import billing.ATVClub;
import exception.DuplicateSubscriptionException;
import exception.InsufficientFundsException;
import exception.InvalidEmailException;
import exception.InvalidPromoCodeException;
import exception.InvalidSubscriptionException;
import exception.PromoCodeExpiredException;
import exception.SubscriptionNotFoundException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import model.ATV;
import model.CorporateATV;
import model.ProtectiveGear;
import model.PromoCode;
import model.UserATV;
import net.datafaker.Faker;
import repository.ATVRepository;
import servise.impl.EmailNotification;
import servise.impl.SmsNotification;

public final class Main {
  private Main() {}

  public static void main(String[] args) throws DuplicateSubscriptionException,
      SubscriptionNotFoundException, PromoCodeExpiredException, InsufficientFundsException {
    ATVRepository repository = new ATVRepository("jdbc:h2:./data/atv_club");
    repository.initDatabase();
    ATVClub club = new ATVClub(repository, new EmailNotification(), new SmsNotification());
    boolean firstRun = club.getRegisteredCount() == 0;
    if (firstRun) {
      generateTestUsers(club, 50);
      System.out.println("Первый запуск. Созданы 50 записей в файловой БД.");
    } else {
      System.out.println("Повторный запуск. Сохранённые аренды прочитаны из H2.");
    }

    Map<String, String> contacts = repository.contacts();
    System.out.println("Количество клиентов: " + contacts.size());
    System.out.println("Прогноз выручки: " + club.calculateTotalRevenue() + " руб.");
    System.out.println("Количество аренд Monster-Track: " + club.countByPlan("Monster-Track"));
    List<ATV> vip = club.findVipClients(new BigDecimal("3000"));
    System.out.println("VIP с чеком свыше 3000 руб.: " + vip.size());
    vip.stream().limit(5).forEach(r -> System.out.println("  " + r.getOwner() + " / " + r.getTariff()));

    String firstEmail = contacts.keySet().iterator().next();
    if (firstRun) {
      for (String email : contacts.keySet().stream().limit(2).toList()) {
        club.processPaymentByEmail(email);
      }
    }
    demonstrateErrors(club, firstEmail, contacts.get(firstEmail));
  }

  private static void demonstrateErrors(ATVClub club, String email, String phone)
      throws DuplicateSubscriptionException, SubscriptionNotFoundException,
      PromoCodeExpiredException, InsufficientFundsException {
    int before = club.getRegisteredCount();
    ATV existing = club.findRental(email);
    try {
      club.registerRental(email, phone, existing);
    } catch (DuplicateSubscriptionException e) {
      show(e);
    }
    try {
      club.registerRental("без-адреса", phone, existing);
    } catch (InvalidEmailException e) {
      show(e);
    }
    try {
      club.processPaymentByEmail("missing@example.invalid");
    } catch (SubscriptionNotFoundException e) {
      show(e);
    }
    try {
      club.registerRental("invalid@example.com", phone,
          new UserATV("Анна", BigDecimal.ONE.negate(), BigDecimal.ZERO));
    } catch (InvalidSubscriptionException e) {
      show(e);
    }
    try {
      new PromoCode("BAD CODE", BigDecimal.TEN, LocalDate.now());
    } catch (InvalidPromoCodeException e) {
      show(e);
    }
    try {
      new PromoCode("OLD", BigDecimal.TEN, LocalDate.now().minusDays(1)).validateOn(LocalDate.now());
    } catch (PromoCodeExpiredException e) {
      show(e);
    }
    try {
      club.processPaymentByEmail("rider49@example.com");
    } catch (InsufficientFundsException e) {
      show(e);
    }
    System.out.printf("Записей до и после проверок: %d / %d%n", before, club.getRegisteredCount());
  }

  private static void show(Exception error) {
    System.out.println(error.getClass().getSimpleName() + ": " + error.getMessage());
  }

  public static void generateTestUsers(ATVClub club, int count)
      throws DuplicateSubscriptionException {
    if (club == null || count < 0) {
      throw new IllegalArgumentException("Нужны клуб и неотрицательное количество клиентов");
    }
    Faker faker = new Faker(Locale.forLanguageTag("ru"));

    String[] tariffs = {"Стандарт", "Спорт", "Monster-Track"};
    String[] equipment = {"Шлем", "Защитный костюм", "Перчатки", "Защита колен", "Защита спины"};

    for (int i = 0; i < count; i++) {
      String email = String.format(Locale.ROOT, "rider%02d@example.com", i);
      String tariff = tariffs[faker.random().nextInt(tariffs.length)];
      BigDecimal basePrice = BigDecimal.valueOf(faker.number().numberBetween(600, 1601));
      BigDecimal balance = i == count - 1 ? BigDecimal.ZERO : new BigDecimal("1000000");
      ATV rental;
      if (i % 5 == 0) {
        rental = CorporateATV.builder().owner(faker.company().name()).basePrice(basePrice)
            .tariff(tariff).balance(balance)
            .activeVehiclesCount(faker.number().numberBetween(2, 15)).build();
      } else {
        rental = UserATV.builder().owner(faker.name().fullName()).basePrice(basePrice)
            .tariff(tariff).balance(balance).build();
      }

      int gearCount = faker.number().numberBetween(1, 4);
      for (int j = 0; j < gearCount; j++) {
        ProtectiveGear gear = ProtectiveGear.builder()
            .name(equipment[faker.random().nextInt(equipment.length)])
            .hourlyPrice(BigDecimal.valueOf(faker.number().numberBetween(50, 251))).build();
        rental.addGear(gear, faker.number().numberBetween(1, 5));
      }
      if (rental instanceof UserATV && faker.bool().bool()) {
        rental.addPromo(PromoCode.builder().code("ATV" + i)
            .discountPercent(BigDecimal.valueOf(faker.number().numberBetween(10, 31)))
            .expirationDate(LocalDate.of(2099, 12, 31)).build());
      }
      String phone = String.format(Locale.ROOT, "+7900%07d", i);
      club.registerRental(email, phone, rental);
    }
  }
}
