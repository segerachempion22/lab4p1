package repository;

import exception.DataAccessException;
import exception.DuplicateSubscriptionException;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import model.ATV;
import model.CorporateATV;
import model.PromoCode;
import model.ProtectiveGear;
import model.UserATV;

public final class ATVRepository {
  private final String url;

  public ATVRepository(String url) {
    this.url = Objects.requireNonNull(url);
  }

  private Connection open() throws SQLException {
    return DriverManager.getConnection(url, "sa", "");
  }

  public void initDatabase() {
    try (InputStream schema = ATVRepository.class.getResourceAsStream("/schema.sql");
         Connection connection = open()) {
      if (schema == null) {
        throw new IOException("Не найден ресурс schema.sql");
      }
      String ddl = new String(schema.readAllBytes(), StandardCharsets.UTF_8);
      for (String sql : ddl.split(";")) {
        if (!sql.isBlank()) {
          try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.executeUpdate();
          }
        }
      }
    } catch (SQLException | IOException e) {
      throw new DataAccessException("Не удалось создать таблицы базы данных", e);
    }
  }

  public void save(String email, String phone, ATV rental) throws DuplicateSubscriptionException {
    Objects.requireNonNull(rental);
    try (Connection connection = open()) {
      connection.setAutoCommit(false);
      try {
        insertRental(connection, email, phone, rental);
        insertGear(connection, email, rental);
        insertPromos(connection, email, rental);
        connection.commit();
      } catch (SQLException | DuplicateSubscriptionException | RuntimeException failure) {
        try {
          connection.rollback();
        } catch (SQLException rollbackFailure) {
          failure.addSuppressed(rollbackFailure);
        }
        throw failure;
      }
    } catch (SQLException e) {
      throw new DataAccessException("Не удалось сохранить аренду " + email, e);
    }
  }

  private void insertRental(Connection c, String email, String phone, ATV rental)
      throws SQLException, DuplicateSubscriptionException {
    String sql = """
        INSERT INTO rentals (email, phone, owner_name, rental_type, tariff, base_price, balance, vehicle_count)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """;
    try (PreparedStatement statement = c.prepareStatement(sql)) {
      statement.setString(1, email);
      statement.setString(2, phone);
      statement.setString(3, rental.getOwner());
      statement.setString(4, rental instanceof CorporateATV ? "CORPORATE" : "USER");
      statement.setString(5, rental.getTariff());
      statement.setBigDecimal(6, rental.getBasePrice());
      statement.setBigDecimal(7, rental.getBalance());
      statement.setInt(8, rental instanceof CorporateATV company ? company.getActiveVehiclesCount() : 1);
      statement.executeUpdate();
    } catch (SQLException e) {
      if ("23505".equals(e.getSQLState())) {
        throw new DuplicateSubscriptionException("Email уже зарегистрирован: " + email, e);
      }
      throw e;
    }
  }

  private void insertGear(Connection c, String email, ATV rental) throws SQLException {
    String sql = "INSERT INTO rental_gear (rental_email, gear_name, hourly_price, hours) VALUES (?, ?, ?, ?)";
    try (PreparedStatement statement = c.prepareStatement(sql)) {
      for (ATV.GearRental item : rental.getAppliedGear()) {
        statement.setString(1, email);
        statement.setString(2, item.gear().getName());
        statement.setBigDecimal(3, item.gear().getHourlyPrice());
        statement.setInt(4, item.hours());
        statement.addBatch();
      }
      statement.executeBatch();
    }
  }

  private void insertPromos(Connection c, String email, ATV rental) throws SQLException {
    String sql = "INSERT INTO rental_promos (rental_email, code, discount_percent, expiration_date) VALUES (?, ?, ?, ?)";
    try (PreparedStatement statement = c.prepareStatement(sql)) {
      for (PromoCode promo : rental.getAppliedPromos()) {
        statement.setString(1, email);
        statement.setString(2, promo.getCode());
        statement.setBigDecimal(3, promo.getDiscountPercent());
        statement.setObject(4, promo.getExpirationDate());
        statement.addBatch();
      }
      statement.executeBatch();
    }
  }

  public ATV findByEmail(String email) {
    return readRentals(Objects.requireNonNull(email)).get(email);
  }

  public List<ATV> findAll() {
    return List.copyOf(readRentals(null).values());
  }

  private Map<String, ATV> readRentals(String email) {
    Map<String, ATV> rentals = new LinkedHashMap<>();
    try (Connection c = open()) {
      c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
      c.setAutoCommit(false);
      try (PreparedStatement statement = c.prepareStatement(email == null
          ? "SELECT * FROM rentals ORDER BY email" : "SELECT * FROM rentals WHERE email = ?")) {
        if (email != null) {
          statement.setString(1, email);
        }
        try (ResultSet rows = statement.executeQuery()) {
          while (rows.next()) {
            String owner = rows.getString("owner_name");
            BigDecimal basePrice = rows.getBigDecimal("base_price");
            String tariff = rows.getString("tariff");
            BigDecimal balance = rows.getBigDecimal("balance");
            ATV rental = "CORPORATE".equals(rows.getString("rental_type"))
                ? new CorporateATV(owner, basePrice, tariff, balance, rows.getInt("vehicle_count"))
                : new UserATV(owner, basePrice, tariff, balance);
            rentals.put(rows.getString("email"), rental);
          }
        }
      }
      if (!rentals.isEmpty()) {
        loadGear(c, rentals, email);
        loadPromos(c, rentals, email);
      }
      c.commit();
      return rentals;
    } catch (SQLException e) {
      throw new DataAccessException("Не удалось прочитать аренду", e);
    }
  }

  private void loadGear(Connection c, Map<String, ATV> rentals, String email) throws SQLException {
    try (PreparedStatement statement = c.prepareStatement(email == null
        ? "SELECT * FROM rental_gear ORDER BY id" : "SELECT * FROM rental_gear WHERE rental_email = ? ORDER BY id")) {
      if (email != null) {
        statement.setString(1, email);
      }
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          ProtectiveGear gear = new ProtectiveGear(rows.getString("gear_name"), rows.getBigDecimal("hourly_price"));
          rentals.get(rows.getString("rental_email")).addGear(gear, rows.getInt("hours"));
        }
      }
    }
  }

  private void loadPromos(Connection c, Map<String, ATV> rentals, String email) throws SQLException {
    try (PreparedStatement statement = c.prepareStatement(email == null
        ? "SELECT * FROM rental_promos ORDER BY id" : "SELECT * FROM rental_promos WHERE rental_email = ? ORDER BY id")) {
      if (email != null) {
        statement.setString(1, email);
      }
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          PromoCode promo = new PromoCode(rows.getString("code"), rows.getBigDecimal("discount_percent"),
              rows.getObject("expiration_date", LocalDate.class));
          rentals.get(rows.getString("rental_email")).addPromo(promo);
        }
      }
    }
  }

  public Map<String, String> contacts() {
    Map<String, String> contacts = new LinkedHashMap<>();
    try (Connection c = open();
         PreparedStatement statement = c.prepareStatement("SELECT email, phone FROM rentals ORDER BY email");
         ResultSet rows = statement.executeQuery()) {
      while (rows.next()) {
        contacts.put(rows.getString("email"), rows.getString("phone"));
      }
      return contacts;
    } catch (SQLException e) {
      throw new DataAccessException("Не удалось прочитать контакты клиентов", e);
    }
  }

  public boolean debit(String email, BigDecimal amount) {
    if (amount == null || amount.signum() < 0) {
      throw new IllegalArgumentException("Некорректная сумма списания");
    }
    String sql = "UPDATE rentals SET balance = balance - ? WHERE email = ? AND balance >= ?";
    try (Connection c = open(); PreparedStatement statement = c.prepareStatement(sql)) {
      statement.setBigDecimal(1, amount);
      statement.setString(2, email);
      statement.setBigDecimal(3, amount);
      return statement.executeUpdate() == 1;
    } catch (SQLException e) {
      throw new DataAccessException("Не удалось списать средства", e);
    }
  }
}
