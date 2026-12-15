package com.cards.modules.demo;

import com.cards.modules.accounts.auth.AuthService;
import com.cards.modules.accounts.auth.RegisterRequest;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.content.card.Card;
import com.cards.modules.content.card.CardService;
import com.cards.modules.content.card.CardSide;
import com.cards.modules.content.card.ContentBlock;
import com.cards.modules.content.deck.CreateDeckRequest;
import com.cards.modules.content.deck.DeckService;
import com.cards.modules.content.deck.DeckType;
import com.cards.modules.games.GameModels;
import com.cards.modules.games.GameService;
import com.cards.commons.web.NotFoundException;
import com.cards.modules.media.ImageController;
import com.cards.modules.media.ImageStorage;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;

/** Creates sample content only when explicitly enabled for a fresh demo account. */
@Component
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class DemoData implements ApplicationRunner {
    private static final String EMAIL = "demo@example.invalid";
    private final AuthService auth;
    private final UserRepository users;
    private final DeckService decks;
    private final CardService cards;
    private final GameService games;
    private final ImageStorage images;
    private final JdbcTemplate db;
    @Value("${app.demo.password:}") private String password;

    @Override public void run(ApplicationArguments args) throws Exception {
        if (password.length() < 8 || password.length() > 72) {
            throw new IllegalStateException("DEMO_PASSWORD must contain 8–72 characters when demo is enabled");
        }
        var records = db.query("SELECT user_id, deck_id, event_id, completed FROM demo_installation WHERE name='default'",
            (rs, row) -> new Installation(rs.getLong(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getBoolean(4)));
        Installation installation;
        if (records.isEmpty()) {
            // Never attach demo content to an unrelated pre-existing account.
            if (users.existsByEmail(EMAIL)) {
                log.info("Demo account already exists; sample content is left unchanged");
                return;
            }
            auth.register(new RegisterRequest(EMAIL, "Демонстрация", password));
            Long owner = users.findByEmail(EMAIL).orElseThrow().getId();
            installation = new Installation(owner, null, UUID.randomUUID(), false);
            db.update("INSERT INTO demo_installation(name, user_id, event_id) VALUES ('default', ?, ?)", owner, installation.eventId());
        } else installation = records.getFirst();
        if (installation.completed()) return;
        Long owner = installation.owner();
        String deckId = installation.deckId();
        if (deckId == null) {
            deckId = decks.create(owner, new CreateDeckRequest("Путешествие по миру", "Вопросы для демонстрационной игры", false, DeckType.QUIZ)).getId();
            db.update("UPDATE demo_installation SET deck_id=? WHERE name='default'", deckId);
        }
        int existingCards = cards.list(deckId, owner).size();
        if (existingCards < 1) {
            var saturn = question("Какая планета известна своими кольцами?", "Сатурн", "Марс");
            saturn.setImageId(images.upload(ImageController.deckScope(deckId), illustration(false)).toString());
            cards.create(deckId, owner, saturn);
        }
        if (existingCards < 2) {
            var ocean = question("Какой океан самый большой?", "Тихий", "Атлантический");
            ocean.setImageId(images.upload(ImageController.deckScope(deckId), illustration(true)).toString());
            cards.create(deckId, owner, ocean);
        }
        UUID id = installation.eventId();
        GameModels.Draft draft;
        try { draft = games.get(id, owner); }
        catch (NotFoundException missing) {
        UUID marketImage = images.upload(ImageController.eventScope(id), illustration(false));
        var quiz = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Викторина", deckId);
        var market = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Рынок прогнозов", null, null,
            new GameModels.MarketSettings("Угадаете ли вы следующий ответ?", "Да", "Нет", 60, 0, 1000, true, true, "RETURN", 0, "NONE", 0, marketImage));
        draft = games.save(id, owner, new GameModels.SaveRequest("Демонстрационная игра", 0L, List.of(quiz, market), 1000));
        }
        if (draft.publishedVersionId() == null) games.publish(id, owner, draft.revision());
        db.update("UPDATE demo_installation SET completed=true WHERE name='default'");
        log.info("Created demo account and published demo game");
    }

    private record Installation(Long owner, String deckId, UUID eventId, boolean completed) {}

    private static Card question(String text, String correct, String incorrect) {
        var card = new Card();
        card.setFront(side(text));
        card.setBack(side(correct));
        card.setQuizOptions(List.of(correct, incorrect));
        card.setCorrectOption(0);
        return card;
    }

    private static CardSide side(String text) {
        var block = new ContentBlock();
        block.setType("text");
        block.setContent(text);
        var side = new CardSide();
        side.setBlocks(List.of(block));
        return side;
    }

    // Generate small original illustrations without fetching remote assets.
    private static byte[] illustration(boolean ocean) throws IOException {
        var image = new BufferedImage(800, 450, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(ocean ? new Color(18, 87, 130) : new Color(24, 22, 65));
            g.fillRect(0, 0, 800, 450);
            g.setColor(ocean ? new Color(63, 180, 191) : new Color(234, 178, 101));
            g.fillOval(260, 85, 280, 280);
            g.setColor(ocean ? new Color(177, 229, 205) : new Color(247, 221, 175));
            if (ocean) {
                g.fillOval(300, 130, 130, 70);
                g.fillOval(395, 230, 90, 60);
            } else {
                g.rotate(-0.2, 400, 225);
                g.drawOval(175, 175, 450, 100);
                g.drawOval(170, 170, 460, 110);
            }
        } finally { g.dispose(); }
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
