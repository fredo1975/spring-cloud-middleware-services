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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static fr.bluechipit.dvdtheque.controller.FilmController.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
public class FilmServiceCritiquePresseTest {
    private static final String BASE_URL = "http://localhost:8082";
    private static final String BY_ID_PATH = "/dvdtheque-allocine-service/byId";
    private static final String BY_TITLE_PATH = "/dvdtheque-allocine-service/byTitle";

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

        // Stubs nécessaires pour init() appelé dans le constructeur de FilmService
        lenient().when(hazelcastInstance.<Long, Genre>getMap(FilmService.CACHE_GENRE)).thenReturn(genreMap);
        lenient().when(genreDao.findAll()).thenReturn(List.of());

        lenient().when(environment.getRequiredProperty(ALLOCINE_SERVICE_URL)).thenReturn(BASE_URL);
        lenient().when(environment.getRequiredProperty(ALLOCINE_SERVICE_BY_ID)).thenReturn(BY_ID_PATH);
        lenient().when(environment.getRequiredProperty(ALLOCINE_SERVICE_BY_TITLE)).thenReturn(BY_TITLE_PATH);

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
    @DisplayName("Encodes special characters (&, #, accents, spaces) when querying by title")
    void processRetrieveCritiquePresse_EncodesSpecialCharactersInQuery() {
        Film film = new Film();
        film.setId(10L);
        film.setTitre("L'Été #1 & Cie");
        film.setTitreO("Summer & #1");

        String responseJson = """
				[
				  {
				    "id": 1,
				    "title": "L'Été #1 & Cie",
				    "critiquePresse": [
				      { "id": 100, "newsSource": "Télérama", "rating": 4.5, "author": "Marie Martin" }
				    ]
				  }
				]
				""";

        mockServer.expect(requestTo(containsString("title=L'%C3%89t%C3%A9%20%231%20%26%20Cie")))
                .andExpect(requestTo(containsString("titleO=Summer%20%26%20%231")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        when(filmSaveService.findFilm(10L)).thenReturn(film);

        AtomicInteger invocations = new AtomicInteger();
        BiConsumer<Film, Set<CritiquePresseDto>> consumer = (f, critiques) -> {
            invocations.incrementAndGet();
            assertThat(f).isSameAs(film);
            assertThat(critiques).hasSize(1);
        };

        Film result = filmService.processRetrieveCritiquePresse(10L, consumer, null);

        mockServer.verify();
        assertThat(result).isSameAs(film);
        assertThat(invocations.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("Falls back to titleO when title is blank")
    void processRetrieveCritiquePresse_FallsBackToTitleO() {
        Film film = new Film();
        film.setId(11L);
        film.setTitre("   ");
        film.setTitreO("Unforgiven");

        String responseJson = """
				[
				  {
				    "id": 2,
				    "title": "Impitoyable",
				    "critiquePresse": [
				      { "id": 200, "newsSource": "Positif", "rating": 5.0, "author": "Critic B" }
				    ]
				  }
				]
				""";

        mockServer.expect(requestTo(BASE_URL + BY_TITLE_PATH + "?titleO=Unforgiven"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        when(filmSaveService.findFilm(11L)).thenReturn(film);

        AtomicInteger invocations = new AtomicInteger();
        filmService.processRetrieveCritiquePresse(11L, (f, critiques) -> {
            invocations.incrementAndGet();
            assertThat(critiques).hasSize(1);
        }, null);

        mockServer.verify();
        assertThat(invocations.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("Degrades gracefully on 404 Not Found without calling consumer")
    void processRetrieveCritiquePresse_On404_ReturnsFilmWithoutConsumerCall() {
        Film film = new Film();
        film.setId(12L);
        film.setAllocineFicheFilmId(999999L);

        mockServer.expect(requestTo(BASE_URL + BY_ID_PATH + "?id=999999"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        when(filmSaveService.findFilm(12L)).thenReturn(film);

        @SuppressWarnings("unchecked")
        BiConsumer<Film, Set<CritiquePresseDto>> consumer = mock(BiConsumer.class);

        Film result = filmService.processRetrieveCritiquePresse(12L, consumer, null);

        mockServer.verify();
        assertThat(result).isSameAs(film);
        verifyNoInteractions(consumer);
    }

    @Test
    @DisplayName("Degrades gracefully on 503 Service Unavailable without calling consumer")
    void processRetrieveCritiquePresse_On503_ReturnsFilmWithoutConsumerCall() {
        Film film = new Film();
        film.setId(13L);
        film.setAllocineFicheFilmId(27918L);

        mockServer.expect(requestTo(BASE_URL + BY_ID_PATH + "?id=27918"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        when(filmSaveService.findFilm(13L)).thenReturn(film);

        @SuppressWarnings("unchecked")
        BiConsumer<Film, Set<CritiquePresseDto>> consumer = mock(BiConsumer.class);

        Film result = filmService.processRetrieveCritiquePresse(13L, consumer, null);

        mockServer.verify();
        assertThat(result).isSameAs(film);
        verifyNoInteractions(consumer);
    }

    @Test
    @DisplayName("Does not call RestTemplate when allocineFicheFilmId, titre, and titreO are all missing")
    void processRetrieveCritiquePresse_WhenNoIdentifiersPresent_DoesNotCallRestTemplate() {
        Film film = new Film();
        film.setId(14L);
        film.setAllocineFicheFilmId(null);
        film.setTitre("   ");
        film.setTitreO(null);

        when(filmSaveService.findFilm(14L)).thenReturn(film);

        @SuppressWarnings("unchecked")
        BiConsumer<Film, Set<CritiquePresseDto>> consumer = mock(BiConsumer.class);

        Film result = filmService.processRetrieveCritiquePresse(14L, consumer, null);

        // Aucune attente enregistrée sur mockServer : verify() garantit 0 requête HTTP
        mockServer.verify();
        assertThat(result).isSameAs(film);
        verifyNoInteractions(consumer);
    }
}
