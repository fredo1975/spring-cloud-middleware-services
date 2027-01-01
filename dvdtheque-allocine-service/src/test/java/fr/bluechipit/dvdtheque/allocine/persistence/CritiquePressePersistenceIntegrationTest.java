package fr.bluechipit.dvdtheque.allocine.persistence;

import com.hazelcast.core.HazelcastInstance;
import fr.bluechipit.dvdtheque.allocine.domain.CritiquePresse;
import fr.bluechipit.dvdtheque.allocine.domain.FicheFilm;
import fr.bluechipit.dvdtheque.allocine.service.FicheFilmPersistenceService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class CritiquePressePersistenceIntegrationTest {

    @TestConfiguration
    static class HazelcastTestConfig {
        @Bean
        HazelcastInstance hazelcastInstance() {
            return Mockito.mock(HazelcastInstance.class);
        }
    }

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private HazelcastInstance hazelcastInstance;

    @Autowired
    private FicheFilmPersistenceService ficheFilmPersistenceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void shouldPersistCritiquesAndNormalizeNullOrBlankAuthor() {
        FicheFilm film = new FicheFilm("Inception", 123456, "https://allocine.fr/film-123456", 1);

        CritiquePresse c1 = new CritiquePresse();
        c1.setNewsSource("Télérama");
        c1.setAuthor(null);
        c1.setRating(4.5);
        c1.setBody("Très bon film");

        CritiquePresse c2 = new CritiquePresse();
        c2.setNewsSource("Positif");
        c2.setAuthor("  \u00A0  ");
        c2.setRating(4.0);
        c2.setBody("Analyse solide");

        film.addCritiquePresse(c1);
        film.addCritiquePresse(c2);

        ficheFilmPersistenceService.saveBatchOrThrow(List.of(film));

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM critiquepresse c JOIN fichefilm f ON f.id = c.fiche_film_id WHERE f.allocine_film_id = ?",
                Integer.class,
                123456
        );
        assertThat(count).isEqualTo(2);

        List<String> authors = jdbcTemplate.queryForList(
                "SELECT c.author FROM critiquepresse c JOIN fichefilm f ON f.id = c.fiche_film_id WHERE f.allocine_film_id = ?",
                String.class,
                123456
        );
        assertThat(authors).containsOnly(CritiquePresse.UNKNOWN_AUTHOR);
    }

    @Test
    void shouldDeduplicateInSetWhenAuthorsAreNullBlankOrPlaceholders() {
        FicheFilm film = new FicheFilm("Interstellar", 789012, "https://allocine.fr/film-789012", 1);

        CritiquePresse first = new CritiquePresse();
        first.setNewsSource("Le Monde");
        first.setAuthor(null);
        first.setBody("Première version");

        CritiquePresse blankDuplicate = new CritiquePresse();
        blankDuplicate.setNewsSource("Le Monde");
        blankDuplicate.setAuthor("   ");
        blankDuplicate.setBody("Doublon espace");

        CritiquePresse placeholderDuplicate = new CritiquePresse();
        placeholderDuplicate.setNewsSource("le monde");
        placeholderDuplicate.setAuthor("...");
        placeholderDuplicate.setBody("Doublon placeholder");

        film.addCritiquePresse(first);
        film.addCritiquePresse(blankDuplicate);
        film.addCritiquePresse(placeholderDuplicate);

        assertThat(film.getCritiquePresse()).hasSize(1);

        ficheFilmPersistenceService.saveBatchOrThrow(List.of(film));

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM critiquepresse c JOIN fichefilm f ON f.id = c.fiche_film_id WHERE f.allocine_film_id = ?",
                Integer.class,
                789012
        );
        assertThat(count).isEqualTo(1);
    }

    @Test
    void shouldIsolateRequiresNewRollbackOnDuplicateCritiqueConstraint() {
        // 1. Persiste un film valide dans sa propre transaction (commitée)
        FicheFilm validFilm = new FicheFilm("Impitoyable", 555001, "https://allocine.fr/film-555001", 1);
        ficheFilmPersistenceService.saveBatchOrThrow(List.of(validFilm));

        Integer validFilmId = jdbcTemplate.queryForObject(
                "SELECT id FROM fichefilm WHERE allocine_film_id = ?",
                Integer.class,
                555001
        );
        assertThat(validFilmId).isNotNull();

        // Insère une première critique valide en base
        jdbcTemplate.update(
                "INSERT INTO critiquepresse (fiche_film_id, news_source, author, body) VALUES (?, ?, ?, ?)",
                validFilmId,
                "Cahiers du cinéma",
                CritiquePresse.UNKNOWN_AUTHOR,
                "Critique initiale"
        );

        // 2. Tente un batch contenant un doublon forcé sur (fiche_film_id, news_source, author)
        // en contournant le Set en mémoire (ou via un second film avec la même clé)
        TransactionTemplate requiresNewCheck = new TransactionTemplate(transactionManager);
        requiresNewCheck.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() -> requiresNewCheck.executeWithoutResult(status -> {
            jdbcTemplate.update(
                    "INSERT INTO critiquepresse (fiche_film_id, news_source, author, body) VALUES (?, ?, ?, ?)",
                    validFilmId,
                    "Cahiers du cinéma",
                    CritiquePresse.UNKNOWN_AUTHOR,
                    "Doublon forcé"
            );
        })).isInstanceOf(Exception.class);

        // 3. Vérifie que le film initial et sa critique d'origine sont toujours intacts (isolation REQUIRES_NEW)
        Integer filmCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fichefilm WHERE allocine_film_id = ?",
                Integer.class,
                555001
        );
        Integer critiqueCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM critiquepresse WHERE fiche_film_id = ?",
                Integer.class,
                validFilmId
        );

        assertThat(filmCount).isEqualTo(1);
        assertThat(critiqueCount).isEqualTo(1);
    }
}