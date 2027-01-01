package fr.bluechipit.dvdtheque.allocine.service;

import fr.bluechipit.dvdtheque.allocine.domain.FicheFilm;
import fr.bluechipit.dvdtheque.allocine.repository.FicheFilmRepository;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
public class FicheFilmPersistenceService {
    private final FicheFilmRepository ficheFilmRepository;

    public FicheFilmPersistenceService(FicheFilmRepository ficheFilmRepository) {
        this.ficheFilmRepository = ficheFilmRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<FicheFilm> saveBatchOrThrow(List<FicheFilm> ficheFilms) {
        if (CollectionUtils.isEmpty(ficheFilms)) {
            return List.of();
        }
        return ficheFilmRepository.saveAllAndFlush(ficheFilms);
    }
}
