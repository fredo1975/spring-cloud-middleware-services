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
        FicheFilm filmOk = newFicheFilm("Scarface", 27918L);
        FicheFilm duplicate1 = newFicheFilm("Inception", 123L);
        FicheFilm duplicate2 = newFicheFilm("Inception Bis", 123L); // même allocine_film_id -> contrainte UNIQUE

        assertThatThrownBy(() ->
                persistenceService.saveBatchOrThrow(List.of(filmOk, duplicate1, duplicate2)))
                .isInstanceOf(DataAccessException.class);

        assertThat(ficheFilmRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("a failed REQUIRES_NEW call does not poison a subsequent REQUIRES_NEW call")
    void saveBatchOrThrow_FailedCallDoesNotAffectSubsequentCall() {
        FicheFilm existing = newFicheFilm("Existing", 500L);
        persistenceService.saveBatchOrThrow(List.of(existing));

        FicheFilm colliding = newFicheFilm("Collision", 500L);
        assertThatThrownBy(() -> persistenceService.saveBatchOrThrow(List.of(colliding)))
                .isInstanceOf(DataAccessException.class);

        FicheFilm nextFilm = newFicheFilm("Interstellar", 114782L);
        List<FicheFilm> savedNext = persistenceService.saveBatchOrThrow(List.of(nextFilm));

        assertThat(savedNext).hasSize(1);
        assertThat(ficheFilmRepository.findAll())
                .extracting(FicheFilm::getAllocineFilmId)
                .containsExactlyInAnyOrder(500L, 114782L);
    }

    private FicheFilm newFicheFilm(String title, Long allocineFilmId) {
        return new FicheFilm(
                title,
                allocineFilmId,
                "https://www.allocine.fr/film/fichefilm-" + allocineFilmId + "/critiques/presse/",
                1
        );
    }
}
