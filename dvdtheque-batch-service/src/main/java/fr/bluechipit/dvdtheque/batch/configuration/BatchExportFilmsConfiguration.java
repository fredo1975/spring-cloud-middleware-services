package fr.bluechipit.dvdtheque.batch.configuration;

import fr.bluechipit.dvdtheque.batch.writer.ExcelStreamFilmWriter;
import model.Film;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.RunIdIncrementer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.support.ListItemReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.env.Environment;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

@Configuration
@EnableScheduling
public class BatchExportFilmsConfiguration {

    protected Logger logger = LoggerFactory.getLogger(BatchExportFilmsConfiguration.class);

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private Environment environment;

    @Autowired
    private AuthorizedClientServiceOAuth2AuthorizedClientManager authorizedClientServiceAndManager;

    public static final String DVDTHEQUE_SERVICE_URL = "dvdtheque-service.url";
    public static final String DVDTHEQUE_SERVICE_ALL = "dvdtheque-service.films";

    @Bean(name = "runExportFilmsJob")
    public Job runExportFilmsJob(Step exportFilmsStep) {
        return new JobBuilder("exportFilms", jobRepository)
                .incrementer(new RunIdIncrementer())
                .start(exportFilmsStep)
                .build();
    }

    @Bean
    @StepScope
    protected ListItemReader<Film> dvdthequeServiceFilmReader(RestTemplate restTemplate) {
        OAuth2AuthorizeRequest authorizeRequest = OAuth2AuthorizeRequest.withClientRegistrationId("keycloak")
                .principal("fr/bluechipit/dvdtheque/batch")
                .build();
        OAuth2AuthorizedClient authorizedClient = this.authorizedClientServiceAndManager.authorize(authorizeRequest);
        OAuth2AccessToken accessToken = Objects.requireNonNull(authorizedClient).getAccessToken();

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.add("Authorization", "Bearer " + accessToken.getTokenValue());

        HttpEntity<?> request = new HttpEntity<>(headers);
        String url = environment.getRequiredProperty(DVDTHEQUE_SERVICE_URL)
                + environment.getRequiredProperty(DVDTHEQUE_SERVICE_ALL)
                + "?displayType=TOUS";

        ResponseEntity<List<Film>> filmList = restTemplate.exchange(
                url,
                HttpMethod.GET,
                request,
                new ParameterizedTypeReference<>() {
                }
        );

        List<Film> films = filmList.getBody() != null ? filmList.getBody() : Collections.emptyList();
        logger.info("Issued: filmList.size()={}", films.size());
        return new ListItemReader<>(films);
    }

    @Bean
    protected ExcelStreamFilmWriter excelFilmWriter() {
        return new ExcelStreamFilmWriter();
    }

    @Bean
    protected Step exportFilmsStep(
            ListItemReader<Film> reader,
            @Qualifier("exportBatchTaskExecutor") AsyncTaskExecutor exportBatchTaskExecutor) {
        return new StepBuilder("exportFilms", jobRepository)
                .<Film, Film>chunk(800)
                .reader(reader)
                .writer(excelFilmWriter())
                .taskExecutor(exportBatchTaskExecutor)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(name = "exportBatchTaskExecutor")
    public AsyncTaskExecutor exportBatchTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(15);
        executor.setMaxPoolSize(20);
        executor.setQueueCapacity(30);
        executor.setThreadNamePrefix("film-export-");
        executor.initialize();
        return executor;
    }
}