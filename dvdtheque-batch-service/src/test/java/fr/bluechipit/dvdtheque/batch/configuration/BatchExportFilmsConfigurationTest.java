package fr.bluechipit.dvdtheque.batch.configuration;

import enums.DvdFormat;
import enums.FilmOrigine;
import model.Dvd;
import model.Film;
import model.Personne;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.configuration.support.MapJobRegistry;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;

@ActiveProfiles("test-export")
@SpringBootTest
@WithMockUser(roles = "user")
@Import(TestSecurityConfig.class)
public class BatchExportFilmsConfigurationTest {

	private static final Logger logger = LoggerFactory.getLogger(BatchExportFilmsConfigurationTest.class);

	@Autowired
	@Qualifier(value = "runExportFilmsJob")
	private Job job;

	@Autowired
	private JobRepository jobRepository;

	@MockitoBean
	private RestTemplate restTemplate;

	@MockitoBean
	private AuthorizedClientServiceOAuth2AuthorizedClientManager authorizedClientServiceAndManager;

	private Film buildFilm() {
		Film film = new Film();
		film.setId(1L);
		film.setTitre("film");
		film.setAnnee(2012);
		film.setOrigine(FilmOrigine.DVD);
		film.setTmdbId(1L);
		film.setVu(false);
		film.setDateInsertion(LocalDate.of(2013, 10, 1));

		Dvd dvd = new Dvd();
		dvd.setAnnee(2013);
		dvd.setDateRip(LocalDate.of(2013, 8, 1));
		dvd.setFormat(DvdFormat.DVD);
		dvd.setRipped(true);
		dvd.setZone(2);
		film.setDvd(dvd);

		Personne actor = new Personne();
		actor.setId(1L);
		actor.setNom("Tom Cruise");
		film.setActeur(new HashSet<>(List.of(actor)));

		Personne director = new Personne();
		director.setId(2L);
		director.setNom("David Lynch");
		film.setRealisateur(new HashSet<>(List.of(director)));

		return film;
	}

	@SuppressWarnings("unchecked")
	@Test
	public void launchExportFilmsJob() throws Exception {
		List<Film> films = List.of(buildFilm());
		ResponseEntity<List<Film>> filmResponse = new ResponseEntity<>(films, HttpStatus.ACCEPTED);

		OAuth2AuthorizedClient authorizedClient = new OAuth2AuthorizedClient(
				ClientRegistration
						.withRegistrationId("keycloak")
						.clientId("dvdtheque")
						.clientSecret("sd")
						.authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
						.tokenUri("http://localhost:8080/auth/realms/dvdtheque/protocol/openid-connect/token")
						.build(),
				"batch",
				new OAuth2AccessToken(
						OAuth2AccessToken.TokenType.BEARER,
						"c29tZS10b2tlbg==",
						Instant.now().minus(Duration.ofMinutes(1)),
						Instant.now().plus(Duration.ofMinutes(4))
				)
		);

		Mockito.when(authorizedClientServiceAndManager.authorize(any())).thenReturn(authorizedClient);
		Mockito.when(restTemplate.exchange(
						Mockito.any(String.class),
						Mockito.<HttpMethod>any(),
						Mockito.<HttpEntity<?>>any(),
						Mockito.any(ParameterizedTypeReference.class)))
				.thenReturn(filmResponse);

		JobParameters jobParameters = new JobParametersBuilder()
				.addDate("TIMESTAMP", new Date())
				.toJobParameters();

		TaskExecutorJobOperator jobOperator = new TaskExecutorJobOperator();
		jobOperator.setJobRepository(jobRepository);
		jobOperator.setJobRegistry(new MapJobRegistry());
		jobOperator.afterPropertiesSet();

		JobExecution jobExecution = jobOperator.start(job, jobParameters);

		jobExecution.getAllFailureExceptions()
				.forEach(ex -> logger.error("Job failure: {}", ex.toString(), ex));

		for (StepExecution step : jobExecution.getStepExecutions()) {
			logger.info(
					"Step '{}' -> status={}, exitCode={}, readCount={}, writeCount={}, exitDesc='{}'",
					step.getStepName(),
					step.getStatus(),
					step.getExitStatus().getExitCode(),
					step.getReadCount(),
					step.getWriteCount(),
					step.getExitStatus().getExitDescription()
			);
			step.getFailureExceptions()
					.forEach(ex -> logger.error("Step failure in {}: {}", step.getStepName(), ex.toString(), ex));
		}

		Map<String, BatchStatus> stepStatuses = jobExecution.getStepExecutions().stream()
				.collect(Collectors.toMap(
						StepExecution::getStepName,
						StepExecution::getStatus,
						(first, second) -> second
				));

		assertEquals(BatchStatus.COMPLETED, stepStatuses.get("exportFilms"));
		assertEquals(BatchStatus.COMPLETED, jobExecution.getStatus());
	}
}