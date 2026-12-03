package repository;

import billing.ATVClub;
import exception.DataAccessException;
import exception.DuplicateSubscriptionException;
import exception.InsufficientFundsException;
import exception.PromoCodeExpiredException;
import exception.SubscriptionNotFoundException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import model.ATV;
import model.CorporateATV;
import model.PromoCode;
import model.ProtectiveGear;
import model.UserATV;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ATVRepositoryTest {
  private static final String EMAIL = "ivan@example.com";
  private static final String PHONE = "+79001234567";
  private ATVRepository repository;
  private ATVClub club;
  private final List<String> recipients = new ArrayList<>();

  @BeforeEach
  void createDatabase() {
    repository = new ATVRepository("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
    repository.initDatabase();
    club = new ATVClub(repository, (msg, email) -> recipients.add(email),
        (msg, phone) -> recipients.add(phone));
  }

  private UserATV user() {
    return new UserATV("Иван", new BigDecimal("1000"), "Спорт", new BigDecimal("5000"));
  }

  @Test
  void saveAndLoadTwoOptionsAndPromo() throws Exception {
    UserATV original = user();
    original.addGear(new ProtectiveGear("Шлем", new BigDecimal("100")), 2);
    original.addGear(new ProtectiveGear("Костюм", new BigDecimal("200")), 2);
    original.addPromo(new PromoCode("ATV10", BigDecimal.TEN, LocalDate.now().plusDays(30)));
    club.registerRental(EMAIL, PHONE, original);
    repository.initDatabase();

    ATV loaded = repository.findByEmail(EMAIL);

    assertInstanceOf(UserATV.class, loaded);
    assertEquals(List.of("Шлем", "Костюм"), loaded.getAppliedGear().stream()
        .map(item -> item.gear().getName()).toList());
    assertEquals("ATV10", loaded.getAppliedPromos().get(0).getCode());
    assertEquals(original.calculateBillingPrice(), loaded.calculateBillingPrice());
    assertEquals(new BigDecimal("1890.00"), loaded.calculateBillingPrice());
    assertEquals(PHONE, repository.contacts().get(EMAIL));
  }

  @Test
  void corporateFleetAndStreamAnalytics() throws Exception {
    CorporateATV fleet = new CorporateATV("Клуб", new BigDecimal("1000"), "Стандарт",
        new BigDecimal("10000"), 5);
    club.registerRental(EMAIL, PHONE, user());
    club.registerRental("club@example.com", PHONE, fleet);

    assertEquals(5, assertInstanceOf(CorporateATV.class,
        club.findRental("club@example.com")).getActiveVehiclesCount());
    assertEquals(new BigDecimal("6500.00"), club.calculateTotalRevenue());
    assertEquals(List.of("Клуб"), club.findVipClients(new BigDecimal("1500")).stream()
        .map(ATV::getOwner).toList());
    assertEquals(1, club.countByPlan("Спорт"));
  }

  @Test
  void duplicateDoesNotReplaceOwnerOrBalance() throws Exception {
    club.registerRental(EMAIL, PHONE, user());
    assertThrows(DuplicateSubscriptionException.class, () -> club.registerRental(
        "IVAN@example.com", PHONE, new UserATV("Другой", BigDecimal.ONE, BigDecimal.ZERO)));
    assertEquals(1, repository.findAll().size());
    assertEquals("Иван", club.findRental(EMAIL).getOwner());
  }

  @Test
  void failedChildInsertRollsBackWholeRental() {
    UserATV user = user();
    user.addGear(new ProtectiveGear("А".repeat(300), BigDecimal.TEN));
    assertThrows(DataAccessException.class, () -> repository.save(EMAIL, PHONE, user));
    assertNull(repository.findByEmail(EMAIL));
    assertTrue(repository.contacts().isEmpty());
  }

  @Test
  void insufficientFundsAndMissingEmailSendNoReceipt() throws Exception {
    club.registerRental(EMAIL, PHONE, new UserATV("Иван", BigDecimal.TEN, BigDecimal.ONE));
    assertThrows(InsufficientFundsException.class, () -> club.processPaymentByEmail(EMAIL));
    assertThrows(SubscriptionNotFoundException.class,
        () -> club.processPaymentByEmail("missing@example.com"));
    assertTrue(recipients.isEmpty());
    assertEquals(0, club.findRental(EMAIL).getBalance().compareTo(BigDecimal.ONE));
  }

  @Test
  void expiredPromoSurvivesReloadAndBlocksDebit() throws Exception {
    UserATV user = user();
    user.addPromo(new PromoCode("OLD", BigDecimal.ONE, LocalDate.now().minusDays(1)));
    club.registerRental(EMAIL, PHONE, user);
    assertThrows(PromoCodeExpiredException.class, () -> club.processPaymentByEmail(EMAIL));
    assertTrue(recipients.isEmpty());
    assertEquals(0, club.findRental(EMAIL).getBalance().compareTo(user.getBalance()));
  }

  @Test
  void successfulPaymentPersistsAndNotifiesBothContacts() throws Exception {
    club.registerRental(EMAIL, PHONE, user());
    club.processPaymentByEmail(EMAIL);
    assertEquals(0, new BigDecimal("3500").compareTo(club.findRental(EMAIL).getBalance()));
    assertEquals(List.of(EMAIL, PHONE), recipients);
  }
}
