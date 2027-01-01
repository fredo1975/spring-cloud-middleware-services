package fr.bluechipit.dvdtheque.integration.allocine.service;

import fr.bluechipit.dvdtheque.allocine.AllocineServiceApplication;
import fr.bluechipit.dvdtheque.allocine.domain.CritiquePresse;
import fr.bluechipit.dvdtheque.allocine.domain.FicheFilm;
import fr.bluechipit.dvdtheque.allocine.config.test.HazelcastConfiguration;
import fr.bluechipit.dvdtheque.allocine.service.AllocineService;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;
import java.io.IOException;
import java.text.ParseException;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = {HazelcastConfiguration.class, AllocineServiceApplication.class})
@ActiveProfiles("test")
public class AllocineServiceIntegrationTest {
	@MockitoBean
	JwtDecoder jwtDecoder;
	protected Logger logger = LoggerFactory.getLogger(AllocineServiceIntegrationTest.class);
	@Autowired
	private AllocineService allocineService;

	private FicheFilm saveFilm() {
		FicheFilm ficheFilm = new FicheFilm("title",1555L,"url",1);
		CritiquePresse cp = new CritiquePresse();
		cp.setAuthor("author1");
		cp.setBody("body1");
		cp.setNewsSource("source1");
		cp.setRating(4d);
		cp.setFicheFilm(ficheFilm);
		ficheFilm.addCritiquePresse(cp);
		FicheFilm ficheFilmSaved = allocineService.saveFicheFilm(ficheFilm);
		assertNotNull(ficheFilmSaved);
		return ficheFilmSaved;
	}

	@Test
	@Tag("live")
	@Transactional
	//@Disabled
	public void retrieveAllocineScrapingFicheFilmTest() throws IOException {
		allocineService.scrapAllAllocineFicheFilm();
		TestTransaction.flagForCommit();
		List<FicheFilm> allFicheFilmFromPageRetrievedFromDb = allocineService.retrieveAllFicheFilm();
		//assertEquals(28,allFicheFilmFromPageRetrievedFromDb.size());
		assertTrue(allFicheFilmFromPageRetrievedFromDb.size()>10);
		FicheFilm ficheFilm0 = allFicheFilmFromPageRetrievedFromDb.get(0);
		Optional<FicheFilm> optionalFicheFilmRetrievedFromCache = allocineService.findInCacheByFicheFilmId(ficheFilm0.getAllocineFilmId());
		assertEquals(optionalFicheFilmRetrievedFromCache.get(),ficheFilm0);

		Optional<FicheFilm> optionalFicheFilmRetrievedFromCache2 = allocineService.findInCacheByFicheFilmId(allFicheFilmFromPageRetrievedFromDb.get(allFicheFilmFromPageRetrievedFromDb.size()-1).getAllocineFilmId());
		assertEquals(optionalFicheFilmRetrievedFromCache2.get(),allFicheFilmFromPageRetrievedFromDb.get(allFicheFilmFromPageRetrievedFromDb.size()-1));
		List<FicheFilm> ficheFilmListDbRetrieved0 = allocineService.retrieveFicheFilmByTitle(ficheFilm0.getTitle());
		assertNotNull(ficheFilmListDbRetrieved0);
		Optional<List<FicheFilm>> ficheFilmCacheRetrievd0 = allocineService.findInCacheByFicheFilmTitle(StringUtils.upperCase(ficheFilmListDbRetrieved0.get(0).getTitle()));
		assertEquals(ficheFilmCacheRetrievd0.get().get(0),ficheFilm0);
	}

	@Test
	@Tag("live")
	@Transactional
	//@Disabled
	public void retrieveAllocineScrapingUnitaryFicheFilmTest() throws IOException {

		allocineService.extractFicheFilm("scarface");
		TestTransaction.flagForCommit();
		Optional<FicheFilm> ficheFilmCacheRetrievd = allocineService.findInCacheByFicheFilmId(900L);
		assertEquals(ficheFilmCacheRetrievd.get().getTitle(),"scarface");
	}

	@Test
	public void paginatedSarch() throws ParseException{
		FicheFilm ficheFilmSaved = saveFilm();
		var page = allocineService.paginatedSearch("", 1, 1, "-id");
		assertNotNull(page);
		assertThat(page.getContent()).isNotEmpty();
		assertThat(page.getContent().size()==1).isTrue();
		var it = page.getContent().iterator();
		assertNotNull(it);
		var f = it.next();
		assertNotNull(f);
		assertThat(ficheFilmSaved.getTitle()).isEqualTo(f.title());
		var query = "title:eq:it:AND";
		page = allocineService.paginatedSearch(query, 1, 1, "-title");
		assertNotNull(page);
		assertThat(page.getContent()).isNotEmpty();
		assertThat(page.getContent().size()==1).isTrue();
		it = page.getContent().iterator();
		assertNotNull(it);
		f = it.next();
		assertNotNull(f);
		assertThat(ficheFilmSaved.getTitle()).isEqualTo(f.title());
	}

	@Test
	public void retrieveFicheFilmByTitle_AndById_ShouldPopulateCacheThenServeFromIt() {
		FicheFilm ficheFilm = new FicheFilm("hermetic-cache-film", 99901L, "url-cache", 1);
		CritiquePresse cp = new CritiquePresse();
		cp.setAuthor("cache-author");
		cp.setBody("cache-body");
		cp.setNewsSource("cache-source");
		cp.setRating(3d);
		cp.setFicheFilm(ficheFilm);
		ficheFilm.addCritiquePresse(cp);
		FicheFilm saved = allocineService.saveFicheFilm(ficheFilm);
		assertNotNull(saved);

		// First call goes to the database and populates the title cache
		List<FicheFilm> byTitle = allocineService.retrieveFicheFilmByTitle(saved.getTitle());
		assertThat(byTitle).isNotEmpty();
		Optional<List<FicheFilm>> cachedByTitle =
				allocineService.findInCacheByFicheFilmTitle(StringUtils.upperCase(saved.getTitle()));
		assertThat(cachedByTitle).isPresent();
		assertThat(cachedByTitle.get()).isNotEmpty();

		// First call by allocine id goes to the database and populates the id cache
		Optional<FicheFilm> byId = allocineService.findByFicheFilmId(saved.getAllocineFilmId());
		assertThat(byId).isPresent();
		Optional<FicheFilm> cachedById = allocineService.findInCacheByFicheFilmId(saved.getAllocineFilmId());
		assertThat(cachedById).isPresent();
		assertThat(cachedById.get().getAllocineFilmId()).isEqualTo(saved.getAllocineFilmId());
	}
}
