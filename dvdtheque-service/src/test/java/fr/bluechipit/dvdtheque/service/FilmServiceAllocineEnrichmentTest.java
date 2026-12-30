package fr.bluechipit.dvdtheque.service;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import fr.bluechipit.dvdtheque.allocine.model.CritiquePresseDto;
import fr.bluechipit.dvdtheque.dao.domain.Film;
import fr.bluechipit.dvdtheque.dao.domain.Genre;
import fr.bluechipit.dvdtheque.dao.repository.FilmDao;
import fr.bluechipit.dvdtheque.dao.repository.GenreDao;
import fr.bluechipit.dvdtheque.dao.specifications.filter.SpecificationsBuilder;
import fr.bluechipit.dvdtheque.model.ExcelFilmHandler;
import fr.bluechipit.dvdtheque.model.FilmDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import tmdb.model.TmdbServiceCommon;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static fr.bluechipit.dvdtheque.controller.FilmController.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
public class FilmServiceAllocineEnrichmentTest {

    private static final String BASE_URL = "http://localhost:8082";
    private static final String BY_ID_PATH = "/dvdtheque-allocine-service/byId";
    private static final String BY_TITLE_PATH = "/dvdtheque-allocine-service/byTitle";
    private static final String TMDB_BASE_URL = "http://localhost:8081";
    private static final String TMDB_RESULTS_PATH = "/tmdb/results";
    private static final String TMDB_RELEASE_DATE_PATH = "/tmdb/releaseDate";
    private static final String TMDB_CREDITS_PATH = "/tmdb/credits";

    @Mock
    private FilmDao filmDao;

    @Mock
    private GenreDao genreDao;

    @Mock
    private PersonneService personneService;

    @Mock
    private HazelcastInstance hazelcastInstance;

    @Mock
    private IMap<Long, Genre> genreMap;

    @Mock
    private ExcelFilmHandler excelFilmHandler;

    @Mock
    private Environment environment;

    @Mock
    private FilmSaveService filmSaveService;

    @Mock
    private SpecificationsBuilder<Film> specificationsBuilder;

    private MockRestServiceServer mockServer;
    private FilmService filmService;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        this.mockServer = MockRestServiceServer.bindTo(restTemplate).build();

        lenient().when(hazelcastInstance.<Long, Genre>getMap(FilmService.CACHE_GENRE)).thenReturn(genreMap);
        lenient().when(genreDao.findAll()).thenReturn(List.of());

        lenient().when(environment.getRequiredProperty(ALLOCINE_SERVICE_URL)).thenReturn(BASE_URL);
        lenient().when(environment.getRequiredProperty(ALLOCINE_SERVICE_BY_ID)).thenReturn(BY_ID_PATH);
        lenient().when(environment.getRequiredProperty(ALLOCINE_SERVICE_BY_TITLE)).thenReturn(BY_TITLE_PATH);

        lenient().when(environment.getRequiredProperty(TMDB_SERVICE_URL)).thenReturn(TMDB_BASE_URL);
        lenient().when(environment.getRequiredProperty(TMDB_SERVICE_RESULTS)).thenReturn(TMDB_RESULTS_PATH);
        lenient().when(environment.getRequiredProperty(TMDB_SERVICE_RELEASE_DATE)).thenReturn(TMDB_RELEASE_DATE_PATH);
        lenient().when(environment.getRequiredProperty(TMDB_SERVICE_CREDITS)).thenReturn(TMDB_CREDITS_PATH);

        lenient().when(environment.getRequiredProperty(TmdbServiceCommon.TMDB_POSTER_PATH_URL))
                .thenReturn("https://image.tmdb.org/t/p/w500");
        lenient().when(environment.getRequiredProperty("batch.save.nb.acteurs")).thenReturn("3");

        this.filmService = new FilmService(
                filmDao,
                genreDao,
                personneService,
                hazelcastInstance,
                excelFilmHandler,
                restTemplate,
                environment,
                filmSaveService,
                specificationsBuilder
        );
    }

    @Test
    @DisplayName("findAllCritiquePresseByAllocineFilmById returns empty set when id is null")
    void findAllCritiquePresseByAllocineFilmById_WhenIdIsNull_ReturnsEmptySet() {
        Set<CritiquePresseDto> result = filmService.findAllCritiquePresseByAllocineFilmById(null);

        mockServer.verify();
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("findAllCritiquePresseByAllocineFilmById supports Long IDs greater than Integer.MAX_VALUE")
    void findAllCritiquePresseByAllocineFilmById_LongId_QueriesWithUriEncoding() {
        long largeId = 3_000_000_000L;
        String json = """
                {
                  "id": 3000000000,
                  "allocineFilmId": 27918,
                  "critiquePresse": [
                    { "id": 1, "newsSource": "Télérama", "rating": 4.5, "author": "Auteur" }
                  ]
                }
                """;

        mockServer.expect(requestTo(BASE_URL + BY_ID_PATH + "?id=3000000000"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        Set<CritiquePresseDto> result = filmService.findAllCritiquePresseByAllocineFilmById(largeId);

        mockServer.verify();
        assertThat(result).hasSize(1);
    }

    @Test
    @DisplayName("findAllCritiquePresseByAllocineFilmById degrades gracefully on 404")
    void findAllCritiquePresseByAllocineFilmById_On404_ReturnsEmptySet() {
        mockServer.expect(requestTo(BASE_URL + BY_ID_PATH + "?id=404"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        Set<CritiquePresseDto> result = filmService.findAllCritiquePresseByAllocineFilmById(404L);

        mockServer.verify();
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("findAllCritiquePresseByAllocineFilmById degrades gracefully when response body critiquePresse is null")
    void findAllCritiquePresseByAllocineFilmById_WhenCritiquePresseIsNull_ReturnsEmptySet() {
        String json = """
                {
                  "id": 12,
                  "allocineFilmId": 27918,
                  "critiquePresse": null
                }
                """;

        mockServer.expect(requestTo(BASE_URL + BY_ID_PATH + "?id=12"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        Set<CritiquePresseDto> result = filmService.findAllCritiquePresseByAllocineFilmById(12L);

        mockServer.verify();
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("saveFilm enriches allocineFicheFilmId as Long and encodes special characters")
    void saveFilm_EnrichesAllocineFicheFilmId_WithEncodedQuery() {
        Long tmdbId = 550L;
        when(filmDao.checkIfTmdbFilmExists(tmdbId)).thenReturn(0);

        mockServer.expect(requestTo(TMDB_BASE_URL + TMDB_RESULTS_PATH + "?tmdbId=550"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        """
                        {
                          "id": 550,
                          "title": "L'Été #1 & Cie",
                          "original_title": "Summer & #1",
                          "poster_path": "/poster.jpg",
                          "release_date": "2024-05-01",
                          "overview": "Synopsis",
                          "runtime": 105,
                          "genres": [],
                          "homepage": ""
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        mockServer.expect(requestTo(TMDB_BASE_URL + TMDB_RELEASE_DATE_PATH + "?tmdbId=550"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        mockServer.expect(requestTo(TMDB_BASE_URL + TMDB_CREDITS_PATH + "?tmdbId=550"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"cast\":[],\"crew\":[]}", MediaType.APPLICATION_JSON));

        mockServer.expect(requestTo(containsString(BY_TITLE_PATH)))
                .andExpect(requestTo(containsString("title=")))
                .andExpect(requestTo(containsString("titleO=SUMMER%20%26%20%231")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "[{\"id\": 3000000001, \"allocineFilmId\": 99999, \"title\": \"L'Été #1 & Cie\"}]",
                        MediaType.APPLICATION_JSON
                ));

        ArgumentCaptor<Film> filmCaptor = ArgumentCaptor.forClass(Film.class);
        when(filmSaveService.saveNewFilm(any(Film.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<FilmDto> saved = filmService.saveFilm(tmdbId, "DVD");

        mockServer.verify();
        verify(filmSaveService).saveNewFilm(filmCaptor.capture());
        assertThat(filmCaptor.getValue().getAllocineFicheFilmId()).isEqualTo(3_000_000_001L);
        assertThat(saved).isPresent();
    }

    @Test
    @DisplayName("saveFilm ignores Allocine enrichment on 503 without failing persistence")
    void saveFilm_WhenAllocineReturns503_StillSavesFilmWithNullAllocineId() {
        Long tmdbId = 551L;
        when(filmDao.checkIfTmdbFilmExists(tmdbId)).thenReturn(0);

        mockServer.expect(requestTo(TMDB_BASE_URL + TMDB_RESULTS_PATH + "?tmdbId=551"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        """
                        {
                          "id": 551,
                          "title": "Test",
                          "original_title": "Test",
                          "poster_path": "/poster.jpg",
                          "release_date": "2024-05-01",
                          "overview": "Synopsis",
                          "runtime": 90,
                          "genres": [],
                          "homepage": ""
                        }
                        """,
                        MediaType.APPLICATION_JSON
                ));

        mockServer.expect(requestTo(TMDB_BASE_URL + TMDB_RELEASE_DATE_PATH + "?tmdbId=551"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        mockServer.expect(requestTo(TMDB_BASE_URL + TMDB_CREDITS_PATH + "?tmdbId=551"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"cast\":[],\"crew\":[]}", MediaType.APPLICATION_JSON));

        mockServer.expect(requestTo(containsString(BY_TITLE_PATH)))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        ArgumentCaptor<Film> filmCaptor = ArgumentCaptor.forClass(Film.class);
        when(filmSaveService.saveNewFilm(any(Film.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<FilmDto> saved = filmService.saveFilm(tmdbId, "DVD");

        mockServer.verify();
        verify(filmSaveService).saveNewFilm(filmCaptor.capture());
        assertThat(filmCaptor.getValue().getAllocineFicheFilmId()).isNull();
        assertThat(saved).isPresent();
    }
}