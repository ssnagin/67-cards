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
import com.cards.modules.games.model.GameModels;
import com.cards.modules.games.engine.GameService;
import com.cards.commons.web.NotFoundException;
import com.cards.modules.media.ImageController;
import com.cards.modules.media.ImageStorage;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Collections;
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
    private final DemoInstallationRepository installations;
    @Value("${app.demo.password:}") private String password;

    @Override public void run(ApplicationArguments args) throws Exception {
        if (password.length() < 8 || password.length() > 72) {
            throw new IllegalStateException("DEMO_PASSWORD must contain 8–72 characters when demo is enabled");
        }
        var existingInstallation = installations.findById("default");
        DemoInstallation installation;
        if (existingInstallation.isEmpty()) {
            // Never attach demo content to an unrelated pre-existing account.
            if (users.existsByEmail(EMAIL)) {
                log.info("Demo account already exists; sample content is left unchanged");
                return;
            }
            auth.register(new RegisterRequest(EMAIL, "Демонстрация", password));
            Long owner = users.findByEmail(EMAIL).orElseThrow().getId();
            installation = installations.save(new DemoInstallation(owner, UUID.randomUUID()));
        } else installation = existingInstallation.orElseThrow();
        if (installation.isCompleted()) return;
        Long owner = installation.getOwner();
        String deckId = installation.getDeckId();
        if (deckId == null) {
            deckId = decks.create(owner, new CreateDeckRequest("Путешествие по миру", "Вопросы для демонстрационной игры", false, DeckType.QUIZ)).getId();
            installation.attachDeck(deckId);
            installations.save(installation);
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
        UUID id = installation.getEventId();
        GameModels.Draft draft;
        try { draft = games.get(id, owner); }
        catch (NotFoundException missing) {
        UUID marketImage = images.upload(ImageController.eventScope(id), illustration(false));
        var quiz = new GameModels.Stage(UUID.randomUUID(), "QUIZ", "Викторина", deckId);
        var market = new GameModels.Stage(UUID.randomUUID(), "MARKET", "Рынок прогнозов", null, null,
            new GameModels.MarketSettings("Угадаете ли вы следующий ответ?", "Да", "Нет", 60, 0, 1000, true, true, "RETURN", 0, "NONE", 0, marketImage));
        var prices = cards.list(deckId, owner).stream()
            .map(card -> new GameModels.JeopardyPrice(card.getId(), 200)).toList();
        var category = new GameModels.JeopardyCategory(UUID.randomUUID(), "Путешествие по миру", deckId, prices);
        var jeopardy = new GameModels.Stage(UUID.randomUUID(), "JEOPARDY", "Своя игра", null, null, null,
            new GameModels.JeopardySettings(List.of(category), 30, 0, "CHOICE", 100, "VOTE", "ALL"));
        var auction = new GameModels.Stage(UUID.randomUUID(), "AUCTION", "Аукцион", null, null, null, null,
            new GameModels.AuctionSettings(45, 50, 10, List.of(
                new GameModels.AuctionLot(UUID.randomUUID(), "Подсказка путешественника", "Получите подсказку ведущего", "Подсказка", 100))));
        var roulette = new GameModels.Stage(UUID.randomUUID(), "ROULETTE", "Рулетка", null, null, null, null, null,
            new GameModels.RouletteSettings(30, 10, 500, Collections.nCopies(37, 1),
                List.of("36", "1.5", "2", "2", "2").stream().map(BigDecimal::new).toList()));
        var caseStage = new GameModels.Stage(UUID.randomUUID(), "CASE", "Кейс с бонусами", null, null, null, null, null, null,
            new GameModels.CaseSettings("HOST", List.of(
                new GameModels.CaseSector(UUID.randomUUID(), "Бонус", 3, "POINTS", 200L, null, null),
                new GameModels.CaseSector(UUID.randomUUID(), "Штраф", 2, "POINTS", -100L, null, null),
                new GameModels.CaseSector(UUID.randomUUID(), "Удача", 1, "PERCENT", null, 10, 20))));
        draft = games.save(id, owner, new GameModels.SaveRequest("Демонстрационная игра", 0L,
            List.of(quiz, market, jeopardy, auction, roulette, caseStage), 1000));
        }
        if (draft.publishedVersionId() == null) games.publish(id, owner, draft.revision());
        installation.complete();
        installations.save(installation);
        log.info("Created demo account and published demo game");
    }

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
