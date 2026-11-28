package fr.bluechipit.dvdtheque.batch.configuration;

import enums.JmsStatus;
import fr.bluechipit.dvdtheque.batch.format.FilmCsvImportFormat;
import fr.bluechipit.dvdtheque.batch.processor.FilmProcessor;
import fr.bluechipit.dvdtheque.batch.writer.DbFilmWriter;
import fr.bluechipit.dvdtheque.batch.writer.ExcelStreamFilmWriter;
import jms.model.JmsStatusMessage;
import model.Film;
import org.apache.commons.lang3.time.StopWatch;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.file.FlatFileItemReader;
import org.springframework.batch.infrastructure.item.file.LineMapper;
import org.springframework.batch.infrastructure.item.file.mapping.BeanWrapperFieldSetMapper;
import org.springframework.batch.infrastructure.item.file.mapping.DefaultLineMapper;
import org.springframework.batch.infrastructure.item.file.mapping.FieldSetMapper;
import org.springframework.batch.infrastructure.item.file.transform.DelimitedLineTokenizer;
import org.springframework.batch.infrastructure.item.file.transform.LineTokenizer;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestTemplate;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@Configuration
public class BatchImportFilmsConfiguration {

	protected Logger logger = LoggerFactory.getLogger(BatchImportFilmsConfiguration.class);
	private static final String DVDTHEQUE_SERVICE_URL = "dvdtheque-service.url";
	private static final String DVDTHEQUE_SERVICE_CLEAN_ALL = "dvdtheque-service.cleanAllFilms";

	@Autowired
	private Environment environment;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	@Qualifier("rippedFlagTasklet")
	private Tasklet rippedFlagTasklet;

	@Autowired
	@Qualifier("retrieveDateInsertionTasklet")
	private Tasklet retrieveDateInsertionTasklet;

	private JmsMessageSender jmsMessageSender;

	@Autowired
	public void setJmsMessageSender(JmsMessageSender jmsMessageSender) {
		this.jmsMessageSender = jmsMessageSender;
	}

	class DvdthequeJobResultListener implements JobExecutionListener {

		@Override
		public void beforeJob(@NonNull JobExecution jobExecution) {
			jmsMessageSender.sendMessage(new JmsStatusMessage<>(
					JmsStatus.IMPORT_INIT, null, 0L, JmsStatus.IMPORT_INIT.statusValue()));
		}

		@Override
		public void afterJob(JobExecution jobExecution) {
            assert jobExecution.getEndTime() != null;
            assert jobExecution.getStartTime() != null;
            long executionTime = jobExecution.getEndTime().getNano() - jobExecution.getStartTime().getNano();
			logger.debug("afterJob executionTime={} s", executionTime / 100);
			if (jobExecution.getStatus() == BatchStatus.COMPLETED) {
				jmsMessageSender.sendMessage(new JmsStatusMessage<>(
                        JmsStatus.IMPORT_COMPLETED_SUCCESS, null, executionTime, JmsStatus.IMPORT_COMPLETED_SUCCESS.statusValue()));
			} else if (jobExecution.getStatus() == BatchStatus.FAILED) {
				jmsMessageSender.sendMessage(new JmsStatusMessage<>(
                        JmsStatus.IMPORT_COMPLETED_ERROR, null, executionTime, JmsStatus.IMPORT_COMPLETED_ERROR.statusValue()));
			}
			String exitDesc = jobExecution.getExitStatus().getExitDescription();
			if (exitDesc.contains("\u0000")) {
				String cleaned = exitDesc.replace("\u0000", "[NULL]");
				jobExecution.setExitStatus(new ExitStatus(
						jobExecution.getExitStatus().getExitCode(),
						cleaned
				));
			}
		}
	}

	@Bean
	protected Tasklet cleanDBTasklet() {
		return new Tasklet() {
			@Autowired
			RestTemplate restTemplate;

			@Autowired
			AuthorizedClientServiceOAuth2AuthorizedClientManager authorizedClientServiceAndManager;

			@Override
			public RepeatStatus execute(@NonNull StepContribution contribution, @NonNull ChunkContext chunkContext) {
				StopWatch watch = new StopWatch();
				watch.start();
				jmsMessageSender.sendMessage(new JmsStatusMessage<>(
                        JmsStatus.CLEAN_DB_INIT, null, 0L, JmsStatus.CLEAN_DB_INIT.statusValue()));
				OAuth2AuthorizeRequest authorizeRequest = OAuth2AuthorizeRequest.withClientRegistrationId("keycloak")
						.principal("batch")
						.build();
				OAuth2AuthorizedClient authorizedClient = this.authorizedClientServiceAndManager.authorize(authorizeRequest);
				OAuth2AccessToken accessToken = Objects.requireNonNull(authorizedClient).getAccessToken();
				HttpHeaders headers = new HttpHeaders();
				headers.setAccept(List.of(MediaType.APPLICATION_JSON));
				headers.setContentType(MediaType.APPLICATION_JSON);
				headers.add("Authorization", "Bearer " + accessToken.getTokenValue());
				HttpEntity<?> request = new HttpEntity<>(headers);
				restTemplate.exchange(
						environment.getRequiredProperty(DVDTHEQUE_SERVICE_URL)
								+ environment.getRequiredProperty(DVDTHEQUE_SERVICE_CLEAN_ALL),
						HttpMethod.PUT,
						request,
						Void.class);
				watch.stop();
				jmsMessageSender.sendMessage(new JmsStatusMessage<>(
                        JmsStatus.CLEAN_DB_COMPLETED, null, watch.getTime(), JmsStatus.CLEAN_DB_COMPLETED.statusValue()));
				logger.debug("database cleaning Time Elapsed: {}", watch.getTime());
				return RepeatStatus.FINISHED;
			}
		};
	}

	@Bean(name = "importFilmsJob")
	public Job importFilmsJob(Step importFilmsStep) {
		logger.info("######## importFilmsJob");
		return new JobBuilder("importFilms", jobRepository)
				.listener(new DvdthequeJobResultListener())
				.start(cleanDBStep())
				.next(importFilmsStep)
				.next(setRippedFlagStep())
				.next(setRetrieveDateInsertionStep())
				.build();
	}

	@Bean
	protected Step cleanDBStep() {
		return new StepBuilder("cleanDBStep", jobRepository)
				.tasklet(cleanDBTasklet(), transactionManager)
				.build();
	}

	@Bean
	protected Step setRippedFlagStep() {
		return new StepBuilder("rippedFlagStep", jobRepository)
				.tasklet(rippedFlagTasklet, transactionManager)
				.build();
	}

	@Bean
	protected Step setRetrieveDateInsertionStep() {
		return new StepBuilder("retrieveDateInsertionStep", jobRepository)
				.tasklet(retrieveDateInsertionTasklet, transactionManager)
				.build();
	}

	@Bean
	@StepScope
	public FlatFileItemReader<FilmCsvImportFormat> reader(
			@Value("#{jobParameters['INPUT_FILE_PATH']}") String inputFilePath) {
		StopWatch watch = new StopWatch();
		watch.start();
		jmsMessageSender.sendMessage(new JmsStatusMessage<>(
				JmsStatus.FILE_ITEM_READER_INIT, null, 0L, JmsStatus.FILE_ITEM_READER_INIT.statusValue()));

		if (inputFilePath == null || inputFilePath.isBlank()) {
			throw new IllegalArgumentException("Job parameter 'INPUT_FILE_PATH' must not be null or blank");
		}

		Path cwd = Path.of("").toAbsolutePath();
		FileSystemResource resource = new FileSystemResource(inputFilePath);
		logger.info("Opening import CSV file: raw='{}', resolved='{}', exists={}, cwd='{}'",
				inputFilePath, resource.getFile().getAbsolutePath(), resource.exists(), cwd);

		if (!resource.exists()) {
			throw new IllegalStateException(
					"Input resource does not exist: " + resource.getFile().getAbsolutePath() + " (cwd=" + cwd + ")");
		}

		FlatFileItemReader<FilmCsvImportFormat> csvFileReader =
				new FlatFileItemReader<>(createFilmCsvImportFormatLineMapper());
		csvFileReader.setResource(resource);
		csvFileReader.setLinesToSkip(1);

		watch.stop();
		jmsMessageSender.sendMessage(new JmsStatusMessage<>(
				JmsStatus.FILE_ITEM_READER_COMPLETED, null, watch.getTime(), JmsStatus.FILE_ITEM_READER_COMPLETED.statusValue()));
		logger.debug("reader Time Elapsed: {} ms", watch.getTime());
		return csvFileReader;
	}

	private LineMapper<FilmCsvImportFormat> createFilmCsvImportFormatLineMapper() {
		StopWatch watch = new StopWatch();
		watch.start();
		jmsMessageSender.sendMessage(new JmsStatusMessage<>(
				JmsStatus.FILM_CSV_LINE_MAPPER_INIT, null, 0L, JmsStatus.FILM_CSV_LINE_MAPPER_INIT.statusValue()));
		DefaultLineMapper<FilmCsvImportFormat> filmLineMapper = new DefaultLineMapper<>();
		filmLineMapper.setLineTokenizer(createFilmCsvImportFormatLineTokenizer());
		filmLineMapper.setFieldSetMapper(createFilmCsvImportFormatInformationMapper());
		watch.stop();
		jmsMessageSender.sendMessage(new JmsStatusMessage<>(
				JmsStatus.FILM_CSV_LINE_MAPPER_COMPLETED, null, watch.getTime(), JmsStatus.FILM_CSV_LINE_MAPPER_COMPLETED.statusValue()));
		logger.debug("createFilmCsvImportFormatLineMapper Time Elapsed: {} ms", watch.getTime());
		return filmLineMapper;
	}

	private LineTokenizer createFilmCsvImportFormatLineTokenizer() {
		StopWatch watch = new StopWatch();
		watch.start();
		jmsMessageSender.sendMessage(new JmsStatusMessage<>(
				JmsStatus.FILM_CSV_LINE_TOKENIZER_INIT, null, 0L, JmsStatus.FILM_CSV_LINE_TOKENIZER_INIT.statusValue()));
		DelimitedLineTokenizer tokenizer = new DelimitedLineTokenizer();
		tokenizer.setDelimiter(";");
		tokenizer.setNames(ExcelStreamFilmWriter.EXCEL_HEADER_TAB);
		tokenizer.setStrict(false);
		watch.stop();
		jmsMessageSender.sendMessage(new JmsStatusMessage<>(
				JmsStatus.FILM_CSV_LINE_TOKENIZER_COMPLETED, null, watch.getTime(), JmsStatus.FILM_CSV_LINE_TOKENIZER_COMPLETED.statusValue()));
		logger.debug("createFilmCsvImportFormatLineTokenizer Time Elapsed: {} ms", watch.getTime());
		return tokenizer;
	}

	private FieldSetMapper<FilmCsvImportFormat> createFilmCsvImportFormatInformationMapper() {
		BeanWrapperFieldSetMapper<FilmCsvImportFormat> mapper = new BeanWrapperFieldSetMapper<>();
		mapper.setTargetType(FilmCsvImportFormat.class);
		return mapper;
	}

	@Bean
	protected FilmProcessor filmProcessor() {
		return new FilmProcessor();
	}

	@Bean
	protected DbFilmWriter filmWriter() {
		return new DbFilmWriter();
	}

	@Bean
	protected Step importFilmsStep(
			FlatFileItemReader<FilmCsvImportFormat> reader,
			@Qualifier("filmBatchTaskExecutor") AsyncTaskExecutor filmBatchTaskExecutor) {
		return new StepBuilder("importFilmsStep", jobRepository)
				.<FilmCsvImportFormat, Film>chunk(50)
				.reader(reader)
				.processor(filmProcessor())
				.writer(filmWriter())
				.taskExecutor(filmBatchTaskExecutor)
				.build();
	}

	@Value("${batch.thread.pool.core.size:5}")
	private int corePoolSize;

	@Value("${batch.thread.pool.max.size:5}")
	private int maxPoolSize;

	@Value("${batch.thread.pool.queue.capacity:25}")
	private int queueCapacity;

	@Bean(name = "filmBatchTaskExecutor")
	public AsyncTaskExecutor filmBatchTaskExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(corePoolSize);
		executor.setMaxPoolSize(maxPoolSize);
		executor.setQueueCapacity(queueCapacity);
		executor.setThreadNamePrefix("film-batch-");
		executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
		executor.setWaitForTasksToCompleteOnShutdown(true);
		executor.setAwaitTerminationSeconds(60);
		executor.initialize();
		return executor;
	}
}