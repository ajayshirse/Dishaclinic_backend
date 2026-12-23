package com.dishaclinic.config;

import com.dishaclinic.entity.Admin;
import com.dishaclinic.repository.AdminRepository;
import com.dishaclinic.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

/**
 * Runs when the backend starts. Two jobs, both safe to repeat:
 *
 * 1) UPGRADE existing admins to Login Number sign-in (nothing is deleted; passwords, e-mails, photos, notifications and history stay as they are):
 *    - admins.email used to be NOT NULL (it was the sign-in name). It is now the optional recovery e-mail, so the column is made nullable.
 *    - every admin without a Login Number gets one: the admin whose e-mail equals app.seed.admin-email gets app.seed.admin-login-number
 *      (if free), everybody else gets 100000 + id. The numbers are written to the start-up log (a Login Number is an ID, not a secret).
 *    - existing e-mails stay "not verified" until the admin verifies them in My Profile.
 *
 * 2) SEED the first admin when that Login Number and e-mail do not exist yet (it never overwrites a password you changed).
 *
 * Settings in .env:
 *   app.seed.admin-login-number    numeric Login Number, 4 to 12 digits (default 100001)
 *   app.seed.admin-password        REQUIRED to seed. There is no built-in default password. It is never written to the log.
 *   app.seed.admin-name, app.seed.admin-email (optional recovery e-mail),
 *   app.seed.admin-email-verified  true only if you own that mailbox and want forgot-password to work right away
 */
@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final AdminRepository admins;
    private final PasswordEncoder passwordEncoder;
    private final DataSource dataSource;

    @Value("${app.seed.admin-name:Disha Admin}")
    private String name;

    @Value("${app.seed.admin-login-number:100001}")
    private String loginNumberText;

    @Value("${app.seed.admin-email:}")
    private String email;

    @Value("${app.seed.admin-email-verified:false}")
    private boolean emailVerified;

    @Value("${app.seed.admin-password:}")
    private String password;

    public DataSeeder(AdminRepository admins, PasswordEncoder passwordEncoder, DataSource dataSource) {
        this.admins = admins;
        this.passwordEncoder = passwordEncoder;
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        allowEmptyRecoveryEmail();
        assignLoginNumbers();
        seedFirstAdmin();
    }

    /** ALTER TABLE admins MODIFY email ... NULL, only when the column is still NOT NULL. A failure is logged and never stops the application. */
    private void allowEmptyRecoveryEmail() {
        String check = "SELECT IS_NULLABLE FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'admins' AND COLUMN_NAME = 'email'";
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(check)) {
            if (rs.next() && "NO".equalsIgnoreCase(rs.getString(1))) {
                try (Statement alter = c.createStatement()) {
                    alter.execute("ALTER TABLE admins MODIFY COLUMN email VARCHAR(254) NULL");
                }
                log.info("DataSeeder: admins.email is now nullable (it is the optional recovery e-mail).");
            }
        } catch (Exception e) {
            log.error("DataSeeder: could not make admins.email nullable ({}). Run manually: ALTER TABLE admins MODIFY COLUMN email VARCHAR(254) NULL;", e.getMessage());
        }
    }

    private void assignLoginNumbers() {
        List<Admin> missing = admins.findByLoginNumberIsNullOrderByIdAsc();
        if (missing.isEmpty()) return;
        Long seedNumber = AuthService.parseLoginNumber(loginNumberText);
        String seedMail = AuthService.normalizeEmail(email);
        for (Admin a : missing) {
            Long number = null;
            if (seedNumber != null && seedMail != null && seedMail.equalsIgnoreCase(a.getEmail()) && !admins.existsByLoginNumber(seedNumber)) number = seedNumber;
            if (number == null) {
                number = 100000L + a.getId();
                while (admins.existsByLoginNumber(number)) number++;   // never a duplicate
            }
            a.setLoginNumber(number);
            admins.save(a);
            log.info("DataSeeder: admin id={} ({}) can now sign in with Login Number {}.", a.getId(), a.getFullName(), number);
        }
    }

    private void seedFirstAdmin() {
        if (password == null || password.isBlank()) {
            log.warn("DataSeeder: app.seed.admin-password is not set, so no admin was seeded.");
            return;
        }
        Long loginNumber = AuthService.parseLoginNumber(loginNumberText);
        if (loginNumber == null) {
            log.error("DataSeeder: app.seed.admin-login-number must be 4 to 12 digits and cannot start with 0. No admin was seeded.");
            return;
        }
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            log.error("DataSeeder: app.seed.admin-password must be 8 to 72 characters. No admin was seeded.");
            return;
        }
        String mail = AuthService.normalizeEmail(email);
        if (admins.existsByLoginNumber(loginNumber)) {
            log.info("DataSeeder: an admin with Login Number {} already exists, nothing to seed.", loginNumber);
            return;
        }
        if (mail != null && admins.existsByEmailIgnoreCase(mail)) {
            log.info("DataSeeder: an admin with the seed e-mail already exists, nothing to seed.");
            return;
        }

        Admin admin = new Admin();
        admin.setFullName(name);
        admin.setLoginNumber(loginNumber);
        admin.setEmail(mail);
        admin.setEmailVerified(mail != null && emailVerified);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setRole("SUPER_ADMIN");
        admin.setActive(true);
        admin.setDesignation("Administrator");
        admins.save(admin);
        log.info("DataSeeder: admin created. Sign in with Login Number {} and the password from app.seed.admin-password.", loginNumber);
    }
}