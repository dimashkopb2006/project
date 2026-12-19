package kz.freelance.marketplace;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Profile("demo")
@Order(100)
class DemoData implements ApplicationRunner {
    private static final String PASSWORD = "DemoKZ25!";
    private final MarketplaceService marketplace;
    private final CategoryRepo categories;

    DemoData(MarketplaceService marketplace, CategoryRepo categories) {
        this.marketplace = marketplace;
        this.categories = categories;
    }

    @Override
    public void run(ApplicationArguments args) {
        AppUser customer = marketplace.register("Айгерим Н.", "client@example.test", PASSWORD, "CUSTOMER", "", "Алматы");
        marketplace.register("Данияр С.", "freelancer@example.test", PASSWORD, "FREELANCER", "Java, Spring Boot, PostgreSQL", "Астана");
        marketplace.register("Аружан К.", "designer@example.test", PASSWORD, "FREELANCER", "Дизайн интерфейсов, фирменный стиль, Figma", "Шымкент");
        marketplace.register("Мадина А.", "writer@example.test", PASSWORD, "FREELANCER", "Редактура, казахский и русский языки", "Алматы");

        create(customer, "Переводы", "Перевести каталог на казахский язык",
            "У локального бренда 18 карточек товара. Нужен естественный казахский текст с сохранением структуры оригинала.", 45_000, 10);
        create(customer, "Дизайн", "Фирменный стиль для кофейни в Алматы",
            "Нужны логотип, базовая палитра и шаблон меню. Примеры и пожелания обсудим перед началом работы.", 90_000, 18);
        create(customer, "Веб-разработка", "Лендинг для школы робототехники",
            "Собрать адаптивную страницу с программой занятий и формой записи. Тексты и фотографии предоставим.", 150_000, 21);
    }

    private ProjectOrder create(AppUser customer, String category, String title, String description, long budget, int days) {
        Long categoryId = categories.findByName(category)
            .orElseGet(() -> categories.save(new Category(category))).getId();
        return marketplace.create(customer, categoryId, title, description, BigDecimal.valueOf(budget), LocalDate.now().plusDays(days));
    }
}
