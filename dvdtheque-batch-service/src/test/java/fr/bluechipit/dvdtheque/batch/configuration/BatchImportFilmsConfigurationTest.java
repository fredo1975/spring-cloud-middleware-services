package fr.bluechipit.dvdtheque.batch.configuration;

import enums.DvdFormat;
import model.Dvd;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

@ActiveProfiles("test-import")
@SpringBootTest
@WithMockUser(roles = "user")
@Import(TestSecurityConfig.class)
public class BatchImportFilmsConfigurationTest {

	private static final Logger logger = LoggerFactory.getLogger(BatchImportFilmsConfigurationTest.class);
	private static final String INPUT_FILE_PATH = "INPUT_FILE_PATH";

	@Autowired
	@Qualifier(value = "importFilmsJob")
	private Job job;

	@Autowired
	private JobRepository jobRepository;

	@Value("${csv.dvd.file.name.import}")
	private String path;

	@MockitoBean
	private RestTemplate restTemplate;

	@MockitoBean
	private AuthorizedClientServiceOAuth2AuthorizedClientManager authorizedClientServiceAndManager;

	@Test
	public void launchImportFilmsJob() throws Exception {
		assertNotNull(path, "Property csv.dvd.file.name.import must not be null");
		assertFalse(path.isBlank(), "Property csv.dvd.file.name.import must not be blank");

		Path resolvedCsvPath = Path.of(path).toAbsolutePath();
		logger.info("Using import CSV path: property='{}', absolute='{}', cwd='{}'",
				path, resolvedCsvPath, Path.of("").toAbsolutePath());
		assertTrue(Files.exists(resolvedCsvPath), "CSV test file does not exist at: " + resolvedCsvPath);

		Dvd dvd = new Dvd();
		dvd.setFormat(DvdFormat.DVD);
		dvd.setZone(2);
		dvd.setAnnee(2022);
		dvd.setRipped(false);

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
						any(String.class),
						eq(HttpMethod.PUT),
						any(HttpEntity.class),
						eq(Void.class)))
				.thenReturn(ResponseEntity.ok().build());

		ResponseEntity<Dvd> dvdRes = new ResponseEntity<>(dvd, HttpStatus.ACCEPTED);
		Mockito.when(restTemplate.exchange(
						any(String.class),
						any(HttpMethod.class),
						any(HttpEntity.class),
						eq(Dvd.class)))
				.thenReturn(dvdRes);

		TaskExecutorJobOperator jobOperator = new TaskExecutorJobOperator();
		jobOperator.setJobRepository(jobRepository);
		jobOperator.setJobRegistry(new MapJobRegistry());
		jobOperator.afterPropertiesSet();

		JobParameters jobParameters = new JobParametersBuilder()
				.addDate("TIMESTAMP", new Date())
				.addString(INPUT_FILE_PATH, path)
				.toJobParameters();

		logger.info("Starting job with parameters: {}", jobParameters.parameters());

		JobExecution jobExecution = jobOperator.start(job, jobParameters);

		jobExecution.getAllFailureExceptions()
				.forEach(ex -> logger.error("Job failure: {}", ex.toString(), ex));

		jobExecution.getStepExecutions().forEach(step -> {
			logger.info("Step {} status={} exitStatus={}",
					step.getStepName(), step.getStatus(), step.getExitStatus().getExitDescription());
			step.getFailureExceptions()
					.forEach(ex -> logger.error("Step failure in {}: {}", step.getStepName(), ex.toString(), ex));
		});

		assertEquals(BatchStatus.COMPLETED, jobExecution.getStatus());
	}
}