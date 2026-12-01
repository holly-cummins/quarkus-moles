package org.acme.mole.javafx;

import java.net.URI;
import java.util.Optional;

import io.quarkiverse.fx.FxPostStartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.acme.mole.feed.ColourFeed;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * A molecam mole drawn with JavaFX, to compare with the AWT mole: one {@link Stage} that shows a single colour from
 * the controller's video feed. It does nothing else: no times, no logo, no clicks. It takes the same
 * {@code -Dmole.*} settings as the AWT mole, and ignores the ones it has no use for.
 * <p>
 * JavaFX draws with its own scene graph, through Prism (Metal on macOS, OpenGL/ES2 or software on Linux), so on
 * macOS each mole has its own JavaFX runtime and Metal pipeline. JavaFX has no way to ask for a window that never
 * takes the keyboard focus, so unlike the other moles these ones do. The window closes, and the mole exits, when the
 * controller goes.
 */
@Singleton
public class JavaFxMole {

    @ConfigProperty(name = "mole.x", defaultValue = "100")
    int x;

    @ConfigProperty(name = "mole.y", defaultValue = "100")
    int y;

    @ConfigProperty(name = "mole.width", defaultValue = "200")
    int width;

    @ConfigProperty(name = "mole.height", defaultValue = "200")
    int height;

    @ConfigProperty(name = "mole.borderless", defaultValue = "false")
    boolean borderless;

    /** The controller's websocket for this mole; without it, the mole stays black until it is closed. */
    @ConfigProperty(name = "mole.video-url")
    Optional<String> videoUrl;

    private Stage stage;
    private Scene scene;

    /** On the JavaFX application thread, once Quarkus has started. */
    void open(@Observes FxPostStartupEvent event) {
        stage = event.getPrimaryStage();
        stage.setTitle("PID " + ProcessHandle.current().pid());
        if (borderless) {
            stage.initStyle(StageStyle.UNDECORATED);
        }
        stage.setAlwaysOnTop(true);
        scene = new Scene(new Region(), width, height, colour(ColourFeed.BACKGROUND));
        stage.setScene(scene);
        stage.setX(x);
        stage.setY(y);
        // The window's outer size, title bar included, as AWT's is
        stage.setWidth(width);
        stage.setHeight(height);
        stage.show();
        // The first pulse paints the scene; once it is done, the window has been drawn
        new AnimationTimer() {
            @Override
            public void handle(long now) {
                stop();
                Platform.runLater(ColourFeed::ready);
            }
        }.start();
        videoUrl.ifPresent(url -> ColourFeed.connect(URI.create(url),
                rgb -> Platform.runLater(() -> scene.setFill(colour(rgb))),
                (dx, dy) -> Platform.runLater(() -> {
                    stage.setX(x + dx);
                    stage.setY(y + dy);
                }),
                () -> Platform.runLater(Platform::exit)));
    }

    private static Color colour(int rgb) {
        return Color.rgb(rgb >> 16 & 0xff, rgb >> 8 & 0xff, rgb & 0xff);
    }
}
