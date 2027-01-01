package fr.bluechipit.dvdtheque.allocine.service;

import com.google.common.util.concurrent.RateLimiter;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import fr.bluechipit.dvdtheque.allocine.domain.CritiquePresse;
import fr.bluechipit.dvdtheque.allocine.domain.FicheFilm;
import fr.bluechipit.dvdtheque.allocine.domain.Page;
import fr.bluechipit.dvdtheque.allocine.dto.FicheFilmRec;
import fr.bluechipit.dvdtheque.allocine.dto.SearchResponseDTO;
import fr.bluechipit.dvdtheque.allocine.repository.FicheFilmRepository;
// commons-collections4 remplace commons-collections 3.x (CVE-2023-2976)
import org.apache.commons.collections4.CollectionUtils;
// commons-collections4 remplace commons-collections 3.x (CVE-2023-2976)
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import specifications.filter.PageRequestBuilder;
import specifications.filter.SpecificationsBuilder;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Service
@CacheConfig(cacheNames = {"ficheFilms","ficheFilmsByTitle"})
@ComponentScan({"fr.fredos.dvdtheque.common.specifications.filter","specifications.filter"})
public class AllocineService {
	protected Logger logger = LoggerFactory.getLogger(AllocineService.class);

	private final FicheFilmPersistenceService ficheFilmPersistenceService;
	private final FicheFilmRepository ficheFilmRepository;
	private final HazelcastInstance instance;
	private final SpecificationsBuilder<FicheFilm> builder;
	private final ExecutorService fixedThreadPool;
	private final RestTemplate restTemplate;

	@Value("${fichefilm.parsing.page}")
	private int nbParsedPage;

	@Value("${scraping.batch.size:50}")
	private int batchSize;

	@Value("${scraping.rate.limit.ms:1000}")
	private long rateLimitMs;

	private IMap<Integer, FicheFilm> mapFicheFilms;
	private IMap<String, List<FicheFilm>> mapFicheFilmsByTitle;
	private AtomicInteger pageNum;
	private final RateLimiter rateLimiter;

	// HTML Selectors - Constants
	private static final String AHREF = "a[href]";
	private static final String HREF = "href";
	private static final String SPAN = "span";
	private static final String P = "p";
	private static final String H2 = "h2";
	private static final String DIV_EVAL_HOLDER = "div.eval-holder";
	private static final String DIV_REVIEWS_PRESS_COMMENT = "div.reviews-press-comment";

	// Rating selectors
	private static final String[] RATING_SELECTORS = {
			"div.rating-mdl.n10.stareval-stars",
			"div.rating-mdl.n20.stareval-stars",
			"div.rating-mdl.n30.stareval-stars",
			"div.rating-mdl.n40.stareval-stars",
			"div.rating-mdl.n50.stareval-stars"
	};

	// URL patterns
	private static final String BASE_URL = "https://www.allocine.fr";
	private static final String LIST_FILM_URL = "/films/";
	private static final String FILM_DELIMITER = "/film/fichefilm_gen_cfilm=";
	private static final String SEARCH_PAGE_DELIMITER = "?page=";
	private static final String CRITIQUE_PRESSE_FILM_BASE_URL = "/film/fichefilm-";
	private static final String CRITIQUE_PRESSE_FILM_END_URL = "/critiques/presse/";
	private static final String AUTO_COMPLETED_URL = "/_/autocomplete/";
	private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.45 Safari/537.36";

	// Retry configuration
	private static final int MAX_RETRY_ATTEMPTS = 3;
	private static final long RETRY_DELAY_MS = 2000;

	@Autowired
	public AllocineService(
			FicheFilmPersistenceService ficheFilmPersistenceService,
			FicheFilmRepository ficheFilmRepository,
			HazelcastInstance instance,
			SpecificationsBuilder<FicheFilm> builder,
			ExecutorService fixedThreadPool,
			RestTemplate restTemplate) {
		this.ficheFilmPersistenceService = ficheFilmPersistenceService;
		this.ficheFilmRepository = ficheFilmRepository;
		this.instance = instance;
		this.builder = builder;
		this.fixedThreadPool = fixedThreadPool;
		this.rateLimiter = RateLimiter.create(1000.0 / rateLimitMs); // permits per second
		this.restTemplate = restTemplate;
		this.init();
	}

	public void init() {
		mapFicheFilms = instance.getMap("ficheFilms");
		mapFicheFilmsByTitle = instance.getMap("ficheFilmsByTitle");
		logger.info("AllocineService initialized with cache maps");
	}

	// ==================== Public API Methods ====================

	@Transactional(readOnly = true)
	public org.springframework.data.domain.Page<FicheFilmRec> paginatedSearch(String query,
																			  Integer offset,
																			  Integer limit,
																			  String sort){
		PageRequest pageRequest = buildDefaultPageRequest(offset, limit, sort);
		org.springframework.data.domain.Page<FicheFilm> page = StringUtils.isEmpty(query)
				? ficheFilmRepository.findAll(pageRequest)
				: ficheFilmRepository.findAll(builder.with(query).build(), pageRequest);

		List<FicheFilmRec> records = page.getContent().stream()
				.map(FicheFilmRec::fromEntity)
				.collect(Collectors.toList());

		return new PageImpl<>(records, pageRequest, page.getTotalElements());
	}

	public List<FicheFilm> retrieveAllFicheFilm() {
		return ficheFilmRepository.findAll();
	}

	public Optional<FicheFilm> retrieveFicheFilm(int id) {
		return ficheFilmRepository.findById(id);
	}

	public List<FicheFilm> retrieveFicheFilmByTitle(String title) {
		if (StringUtils.isEmpty(title)) {
			return Collections.emptyList();
		}

		String normalizedTitle = StringUtils.upperCase(title);
		Optional<List<FicheFilm>> cached = findInCacheByFicheFilmTitle(normalizedTitle);

		if (cached.isPresent()) {
			logger.debug("Cache hit for title: {}", title);
			return cached.get();
		}

		List<FicheFilm> results = new ArrayList<>(
				new HashSet<>(ficheFilmRepository.findByTitle(title))
		);

		if (!results.isEmpty()) {
			mapFicheFilmsByTitle.putIfAbsent(normalizedTitle, results);
		}

		return results;
	}

	public Optional<FicheFilm> findByFicheFilmId(Integer ficheFilmId) {
		if (ficheFilmId == null) {
			return Optional.empty();
		}

		Optional<FicheFilm> cached = findInCacheByFicheFilmId(ficheFilmId);
		if (cached.isPresent()) {
			return cached;
		}

		FicheFilm ficheFilm = ficheFilmRepository.findByFicheFilmId(ficheFilmId);
		if (ficheFilm != null) {
			mapFicheFilms.putIfAbsent(ficheFilmId, ficheFilm);
		}

		return Optional.ofNullable(ficheFilm);
	}

	// ==================== Scraping Methods ====================

	public void scrapAllAllocineFicheFilm() {
		logger.info("Starting sequential scraping of {} pages", nbParsedPage);

		for (int pageNumber = 1; pageNumber <= nbParsedPage; pageNumber++) {
			try {
				Page page = new Page(pageNumber);
				processPage(page);
			} catch (Exception e) {
				logger.error("Failed to process page {}", pageNumber, e);
			}
		}

		logger.info("Sequential scraping completed");
	}

	public ScrapingResult scrapAllAllocineFicheFilmMultithreaded() {
		logger.info("Starting multithreaded scraping of {} pages", nbParsedPage);

		pageNum = new AtomicInteger(0);
		List<Future<PageResult>> futures = new ArrayList<>();

		for (int i = 0; i < nbParsedPage; i++) {
			Callable<PageResult> task = this::processNextPage;
			futures.add(fixedThreadPool.submit(task));
		}

		ScrapingResult result = waitForCompletion(futures);
		logger.info("Multithreaded scraping completed: {}", result);

		return result;
	}

	// ==================== Private Processing Methods ====================

	private PageResult processNextPage() {
		Page page = incrementAndGetPage();

		try {
			return processPage(page);
		} catch (Exception e) {
			logger.error("Error processing page {}", page.getNumPage(), e);
			return new PageResult(page.getNumPage(), 0, false, e.getMessage(), List.of(e.getMessage()));
		}
	}

	private PageResult processPage(Page page) {
		logger.debug("Processing page {}", page.getNumPage());

		Set<FicheFilm> ficheFilms = retrieveAllFicheFilmFromPage(page);

		if (CollectionUtils.isEmpty(ficheFilms)) {
			logger.warn("No films found on page {}", page.getNumPage());
			return new PageResult(page.getNumPage(), 0, true, null, List.of());
		}

		ProcessCritiqueResult critiqueResult;
		synchronized (this) {
			critiqueResult = processCritiquePress(ficheFilms);
		}

		List<String> errors = critiqueResult.errors();
		String summaryError = errors.isEmpty() ? null : errors.get(0);
		boolean success = errors.isEmpty();

		logger.info("Page {} processed: {} films found, {} saved, {} errors",
				page.getNumPage(), ficheFilms.size(), critiqueResult.savedCount(), errors.size());

		return new PageResult(page.getNumPage(), critiqueResult.savedCount(), success, summaryError, errors);
	}

	private ProcessCritiqueResult processCritiquePress(Set<FicheFilm> ficheFilms) {
		List<FicheFilm> toSave = new ArrayList<>();
		List<String> errors = new ArrayList<>();
		int totalSaved = 0;

		for (FicheFilm ficheFilm : ficheFilms) {
			try {
				if (shouldProcessFicheFilm(ficheFilm)) {
					Map<Integer, CritiquePresse> critiques = retrieveCritiquePresseMap(ficheFilm);

					if (MapUtils.isNotEmpty(critiques)) {
						toSave.add(ficheFilm);

						if (toSave.size() >= batchSize) {
							totalSaved += flushBatch(toSave, errors);
						}
					}
				}
			} catch (Exception e) {
				String msg = "Error processing ficheFilm " + ficheFilm.getAllocineFilmId() + ": " + e.getMessage();
				errors.add(msg);
				logger.error(msg, e);
			}
		}

		if (!toSave.isEmpty()) {
			totalSaved += flushBatch(toSave, errors);
		}

		return new ProcessCritiqueResult(totalSaved, List.copyOf(errors));
	}

	private int flushBatch(List<FicheFilm> toSave, List<String> errors) {
		List<FicheFilm> snapshot = List.copyOf(toSave);
		toSave.clear();

		try {
			List<FicheFilm> saved = ficheFilmPersistenceService.saveBatchOrThrow(snapshot);
			cacheSavedFilms(saved);
			return saved.size();
		} catch (DataAccessException batchEx) {
			logger.warn("Batch save failed ({} films), fallback unitaire: {}",
					snapshot.size(), batchEx.getMostSpecificCause().getMessage());

			int savedCount = 0;
			for (FicheFilm film : snapshot) {
				try {
					FicheFilm one = ficheFilmPersistenceService.saveBatchOrThrow(List.of(film)).get(0);
					cacheSavedFilms(List.of(one));
					savedCount++;
				} catch (Exception itemEx) {
					mapFicheFilms.remove(film.getAllocineFilmId());
					String msg = "Film " + film.getAllocineFilmId() + ": " + itemEx.getMessage();
					errors.add(msg);
					logger.error("Failed to persist ficheFilm {}", film.getAllocineFilmId(), itemEx);
				}
			}
			return savedCount;
		}
	}

	private void cacheSavedFilms(List<FicheFilm> savedFilms) {
		for (FicheFilm film : savedFilms) {
			if (film.getAllocineFilmId() != 0) {
				mapFicheFilms.put(film.getAllocineFilmId(), film);
			}
		}
	}

	private boolean shouldProcessFicheFilm(FicheFilm ficheFilm) {
		if (ficheFilm == null || ficheFilm.getAllocineFilmId() == 0) {
			return false;
		}

		// Check cache first
		if (findInCacheByFicheFilmId(ficheFilm.getAllocineFilmId()).isPresent()) {
			logger.debug("FicheFilm {} already in cache, skipping", ficheFilm.getAllocineFilmId());
			return false;
		}

		// Check database
		Optional<FicheFilm> existing = findByFicheFilmId(ficheFilm.getAllocineFilmId());
		return existing.isEmpty();
	}

	private Map<Integer, CritiquePresse> retrieveCritiquePresseMap(FicheFilm ficheFilm) {
		for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
			try {
				rateLimiter.acquire(); // Rate limiting
				return fetchCritiques(ficheFilm);
			} catch (IOException e) {
				logger.warn("Attempt {}/{} failed for film {}: {}",
						attempt, MAX_RETRY_ATTEMPTS, ficheFilm.getAllocineFilmId(), e.getMessage());

				if (attempt < MAX_RETRY_ATTEMPTS) {
					sleep(RETRY_DELAY_MS * attempt);
				}
			}
		}

		logger.error("All retry attempts exhausted for film {}", ficheFilm.getAllocineFilmId());
		return Collections.emptyMap();
	}

	protected Document connect(String url) throws IOException {
		return Jsoup.connect(url)
				.userAgent(USER_AGENT)
				.timeout(10000)
				.get();
	}

	private Map<Integer, CritiquePresse> fetchCritiques(FicheFilm ficheFilm) throws IOException {
		Document document = connect(ficheFilm.getUrl());

		Map<Integer, CritiquePresse> critiquesMap = new HashMap<>();
		Elements reviewSections = document.select(DIV_REVIEWS_PRESS_COMMENT);

		for (Element reviewSection : reviewSections) {
			Map<Integer, CritiquePresse> tempMap = extractNewsSources(reviewSection, ficheFilm);
			extractBodies(reviewSection, tempMap);
			extractRatingsAndAuthors(reviewSection, tempMap);
			critiquesMap.putAll(tempMap);
		}

		return critiquesMap;
	}

	private Map<Integer, CritiquePresse> extractNewsSources(Element reviewSection, FicheFilm ficheFilm) {
		Map<Integer, CritiquePresse> map = new HashMap<>();
		Elements headers = reviewSection.select(H2 + " " + SPAN);
		int index = 0;

		for (Element header : headers) {
			String newsSource = header.text();
			if (StringUtils.isNotEmpty(newsSource)) {
				CritiquePresse critique = new CritiquePresse();
				critique.setNewsSource(newsSource);
				critique.setBody("...");
				critique.setAuthor("...");
				critique.setRating(0.0);
				critique.setFicheFilm(ficheFilm);

				map.put(index++, critique);
				ficheFilm.addCritiquePresse(critique);
			}
		}

		return map;
	}

	private void extractBodies(Element reviewSection, Map<Integer, CritiquePresse> critiquesMap) {
		Elements paragraphs = reviewSection.select(P);
		int index = 0;

		for (Element paragraph : paragraphs) {
			String body = paragraph.text();
			if (StringUtils.isNotEmpty(body)) {
				CritiquePresse critique = critiquesMap.get(index++);
				if (critique != null) {
					critique.setBody(body);
				}
			}
		}
	}

	private void extractRatingsAndAuthors(Element reviewSection, Map<Integer, CritiquePresse> critiquesMap) {
		Elements evalHolders = reviewSection.select(DIV_EVAL_HOLDER);
		int index = 0;

		for (Element evalHolder : evalHolders) {
			CritiquePresse critique = critiquesMap.get(index++);
			if (critique == null) continue;

			String author = evalHolder.text();
			if (StringUtils.isNotEmpty(author)) {
				critique.setAuthor(author);
			}

			Double rating = extractRating(evalHolder);
			critique.setRating(rating);

			if (StringUtils.isEmpty(critique.getBody())) {
				critique.setBody("...");
			}

			logger.debug("Extracted critique: {}", critique);
		}
	}

	private Double extractRating(Element element) {
		for (int i = RATING_SELECTORS.length - 1; i >= 0; i--) {
			if (!element.select(RATING_SELECTORS[i]).isEmpty()) {
				return (double) (i + 1);
			}
		}
		return 0.0;
	}

	public Optional<FicheFilm> extractFicheFilm(String title) {
		if (StringUtils.isBlank(title)) {
			return Optional.empty();
		}

		URI uri = UriComponentsBuilder.fromUriString(BASE_URL + AUTO_COMPLETED_URL + "{title}")
				.buildAndExpand(title)
				.encode()
				.toUri();
		SearchResponseDTO response = restTemplate.getForEntity(uri, SearchResponseDTO.class).getBody();
		if (response != null && CollectionUtils.isNotEmpty(response.results())) {
			var res = response.results().stream()
					.filter(f -> StringUtils.equalsIgnoreCase(f.label(), title))
					.findFirst();

			if (res.isPresent()) {
				var id = res.get().data().id();
				int allocineId;
				try {
					allocineId = Integer.parseInt(id);
				} catch (NumberFormatException e) {
					logger.warn("Invalid AlloCiné film id '{}' for title '{}'", id, title);
					return Optional.empty();
				}

				var ff = new FicheFilm(
						title,
						allocineId,
						BASE_URL + CRITIQUE_PRESSE_FILM_BASE_URL + allocineId + CRITIQUE_PRESSE_FILM_END_URL,
						1000
				);
				ProcessCritiqueResult result = processCritiquePress(Set.of(ff));
				logger.info("Saved {} critiques for film {} (errors: {})",
						result.savedCount(), title, result.errors());
				return Optional.of(ff);
			}
		}
		return Optional.empty();
	}

	private Set<FicheFilm> retrieveAllFicheFilmFromPage(Page page) {
		try {
			rateLimiter.acquire();

			String url = page.getNumPage() == 1
					? BASE_URL + LIST_FILM_URL
					: BASE_URL + LIST_FILM_URL + SEARCH_PAGE_DELIMITER + page.getNumPage();

			Document document = connect(url);

			return extractFicheFilmsFromDocument(document, page.getNumPage());

		} catch (IOException e) {
			logger.error("Failed to retrieve films from page {}", page.getNumPage(), e);
			return Collections.emptySet();
		}
	}

	private Set<FicheFilm> extractFicheFilmsFromDocument(Document document, int pageNumber) {
		Set<FicheFilm> ficheFilms = new HashSet<>();
		Elements links = document.select(AHREF);

		for (Element link : links) {
			String href = link.attr(HREF);

			if (StringUtils.contains(href, FILM_DELIMITER)) {
				try {
					FicheFilm ficheFilm = createFicheFilmFromLink(link, href, pageNumber);
					ficheFilms.add(ficheFilm);
				} catch (Exception e) {
					logger.warn("Failed to parse film from link: {}", href, e);
				}
			}
		}

		logger.debug("Extracted {} films from page {}", ficheFilms.size(), pageNumber);
		return ficheFilms;
	}

	private FicheFilm createFicheFilmFromLink(Element link, String href, int pageNumber) {
		String filmTempId = StringUtils.substringAfter(href, FILM_DELIMITER);
		String filmId = StringUtils.substringBefore(filmTempId, ".html");
		String url = BASE_URL + CRITIQUE_PRESSE_FILM_BASE_URL + filmId + CRITIQUE_PRESSE_FILM_END_URL;

		logger.debug("Created FicheFilm: title={}, id={}, url={}", link.text(), filmId, url);

		return new FicheFilm(link.text(), Integer.parseInt(filmId), url, pageNumber);
	}

	// ==================== Database Operations ====================

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public FicheFilm saveFicheFilm(FicheFilm ficheFilm) {
		try {
			FicheFilm saved = ficheFilmRepository.save(ficheFilm);
			logger.debug("Saved FicheFilm: {}", saved.getAllocineFilmId());
			return saved;
		} catch (Exception e) {
			logger.error("Error saving FicheFilm {}", ficheFilm.getAllocineFilmId(), e);
			return null;
		}
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void saveFicheFilmBatch(List<FicheFilm> ficheFilms) {
		if (CollectionUtils.isEmpty(ficheFilms)) {
			return;
		}

		try {
			ficheFilmRepository.saveAll(ficheFilms);
			logger.info("Saved batch of {} FicheFilms", ficheFilms.size());
		} catch (Exception e) {
			logger.error("Error saving FicheFilm batch of size {}", ficheFilms.size(), e);
		}
	}

	// ==================== Helper Methods ====================

	private PageRequest buildDefaultPageRequest(Integer offset, Integer limit, String sort) {
		int actualLimit = limit != null ? limit : 50;
		int actualOffset = offset != null ? offset : 1;
		String actualSort = StringUtils.isNotEmpty(sort) ? sort : "-creationDate";

		return PageRequestBuilder.getPageRequest(actualLimit, actualOffset, actualSort);
	}

	private synchronized Page incrementAndGetPage() {
		int currentPage = pageNum.incrementAndGet();
		Page page = new Page(currentPage);
		page.setNumPage(currentPage);
		return page;
	}

	private ScrapingResult waitForCompletion(List<Future<PageResult>> futures) {
		int successCount = 0;
		int failureCount = 0;
		int totalSaved = 0;
		List<String> allErrors = new ArrayList<>();

		for (Future<PageResult> future : futures) {
			try {
				PageResult result = future.get();
				totalSaved += result.getSavedCount();

				if (!result.getErrors().isEmpty()) {
					for (String err : result.getErrors()) {
						allErrors.add("Page " + result.getPageNumber() + ": " + err);
					}
				}

				if (result.isSuccess()) {
					successCount++;
				} else {
					failureCount++;
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				String msg = "Scraping task interrupted: " + e.getMessage();
				allErrors.add(msg);
				logger.error(msg, e);
				failureCount++;
			} catch (ExecutionException e) {
				String msg = "Scraping task failed: " + e.getMessage();
				allErrors.add(msg);
				logger.error(msg, e);
				failureCount++;
			}
		}

		return new ScrapingResult(successCount, failureCount, totalSaved, allErrors);
	}

	public Optional<FicheFilm> findInCacheByFicheFilmId(Integer ficheFilmId) {
		FicheFilm ficheFilm = mapFicheFilms.get(ficheFilmId);
		return Optional.ofNullable(ficheFilm);
	}

	public Optional<List<FicheFilm>> findInCacheByFicheFilmTitle(String title) {
		List<FicheFilm> ficheFilms = mapFicheFilmsByTitle.get(title);
		return Optional.ofNullable(ficheFilms);
	}

	private void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			logger.warn("Sleep interrupted", e);
		}
	}

	// ==================== Inner Classes ====================

	public static class PageResult {
		private final int pageNumber;
		private final int savedCount;
		private final boolean success;
		private final String errorMessage;
		private final List<String> errors;

		public PageResult(int pageNumber, int savedCount, boolean success, String errorMessage) {
			this(pageNumber, savedCount, success, errorMessage,
					errorMessage == null ? List.of() : List.of(errorMessage));
		}

		public PageResult(int pageNumber, int savedCount, boolean success,
						  String errorMessage, List<String> errors) {
			this.pageNumber = pageNumber;
			this.savedCount = savedCount;
			this.success = success;
			this.errorMessage = errorMessage;
			this.errors = errors == null ? List.of() : List.copyOf(errors);
		}

		public int getPageNumber() { return pageNumber; }
		public int getSavedCount() { return savedCount; }
		public boolean isSuccess() { return success; }
		public String getErrorMessage() { return errorMessage; }
		public List<String> getErrors() { return errors; }
	}

	public static class ScrapingResult {
		private final int successfulPages;
		private final int failedPages;
		private final int totalSaved;
		private final List<String> errors;

		public ScrapingResult(int successfulPages, int failedPages, int totalSaved) {
			this(successfulPages, failedPages, totalSaved, List.of());
		}

		public ScrapingResult(int successfulPages, int failedPages, int totalSaved, List<String> errors) {
			this.successfulPages = successfulPages;
			this.failedPages = failedPages;
			this.totalSaved = totalSaved;
			this.errors = errors == null ? List.of() : List.copyOf(errors);
		}

		public int getSuccessfulPages() { return successfulPages; }
		public int getFailedPages() { return failedPages; }
		public int getTotalSaved() { return totalSaved; }
		public List<String> getErrors() { return errors; }

		@Override
		public String toString() {
			return String.format("ScrapingResult{successful=%d, failed=%d, totalSaved=%d, errors=%d}",
					successfulPages, failedPages, totalSaved, errors.size());
		}
	}

	private record ProcessCritiqueResult(int savedCount, List<String> errors) {}
}