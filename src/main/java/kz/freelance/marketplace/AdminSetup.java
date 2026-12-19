package kz.freelance.marketplace;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(-100)
class AdminSetup implements ApplicationRunner {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final UserRepo users;
    private final PasswordEncoder passwords;
    private final String email;
    private final String password;

    AdminSetup(UserRepo users, PasswordEncoder passwords,
               @Value("${FREELANCEKZ_ADMIN_EMAIL:}") String email,
               @Value("${FREELANCEKZ_ADMIN_PASSWORD:}") String password) {
        this.users = users;
        this.passwords = passwords;
        this.email = email.strip().toLowerCase(Locale.ROOT);
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<AppUser> admins = users.findByRoleOrderByFullNameAsc("ADMIN");
        if (admins.size() > 1) throw new IllegalStateException("В базе уже больше одного администратора.");
        if (email.isBlank() && password.isEmpty()) return;
        if (!EMAIL.matcher(email).matches() || email.length() > 255) {
            throw new IllegalStateException("Укажи полный адрес почты администратора.");
        }
        if (password.codePointCount(0, password.length()) < 12) {
            throw new IllegalStateException("Пароль администратора слишком короткий: нужно минимум 12 символов.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("Пароль администратора длиннее 72 байт. Выбери более короткую фразу.");
        }
        if (!admins.isEmpty()) {
            AppUser admin = admins.getFirst();
            if (!admin.email.equalsIgnoreCase(email)) {
                throw new IllegalStateException("У этой базы уже есть администратор. Используй его почту.");
            }
            if (!passwords.matches(password, admin.passwordHash)) admin.passwordHash = passwords.encode(password);
            return;
        }
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new IllegalStateException("Эта почта уже занята обычным аккаунтом. Выбери отдельную почту администратора.");
        }
        users.save(new AppUser("Администратор", email, passwords.encode(password), "ADMIN", ""));
    }
}
