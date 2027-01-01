package fr.bluechipit.dvdtheque.allocine.service;

import fr.bluechipit.dvdtheque.allocine.domain.FicheFilm;
import fr.bluechipit.dvdtheque.allocine.repository.FicheFilmRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import(FicheFilmPersistenceService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // évite d'englober REQUIRES_NEW
@ActiveProfiles("test")
public class FicheFilmPersistenceServiceIntegrationTest {
    @Autowired
    private FicheFilmPersistenceService persistenceService;

    @Autowired
    private FicheFilmRepository ficheFilmRepository;

    @AfterEach
    void cleanUp() {
        ficheFilmRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("REQUIRES_NEW rolls back the entire failed batch without leaving partial rows")
    void saveBatchOrThrow_DuplicateInBatch_RollsBackIsolately() {
        FicheFilm filmOk = newFicheFilm("Scarface", 27918);
        FicheFilm duplicate1 = newFicheFilm("Inception", 123);
        FicheFilm duplicate2 = newFicheFilm("Inception Bis", 123); // même allocine_film_id -> contrainte UNIQUE

        assertThatThrownBy(() ->
                persistenceService.saveBatchOrThrow(List.of(filmOk, duplicate1, duplicate2)))
                .isInstanceOf(DataAccessException.class);

        assertThat(ficheFilmRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("a failed REQUIRES_NEW call does not poison a subsequent REQUIRES_NEW call")
    void saveBatchOrThrow_FailedCallDoesNotAffectSubsequentCall() {
        FicheFilm existing = newFicheFilm("Existing", 500);
        persistenceService.saveBatchOrThrow(List.of(existing));

        FicheFilm colliding = newFicheFilm("Collision", 500);
        assertThatThrownBy(() -> persistenceService.saveBatchOrThrow(List.of(colliding)))
                .isInstanceOf(DataAccessException.class);

        FicheFilm nextFilm = newFicheFilm("Interstellar", 114782);
        List<FicheFilm> savedNext = persistenceService.saveBatchOrThrow(List.of(nextFilm));

        assertThat(savedNext).hasSize(1);
        assertThat(ficheFilmRepository.findAll())
                .extracting(FicheFilm::getAllocineFilmId)
                .containsExactlyInAnyOrder(500, 114782);
    }

    private FicheFilm newFicheFilm(String title, int allocineFilmId) {
        return new FicheFilm(
                title,
                allocineFilmId,
                "https://www.allocine.fr/film/fichefilm-" + allocineFilmId + "/critiques/presse/",
                1
        );
    }
}
