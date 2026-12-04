package fr.bluechipit.dvdtheque.allocine.controller;

import fr.bluechipit.dvdtheque.allocine.domain.FicheFilm;
import fr.bluechipit.dvdtheque.allocine.dto.FicheFilmRec;
import fr.bluechipit.dvdtheque.allocine.service.AllocineService;
import jakarta.annotation.security.RolesAllowed;
// commons-collections4 remplace commons-collections 3.x (CVE-2023-2976)
import org.apache.commons.collections4.CollectionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/dvdtheque-allocine-service")
public class AllocineController {
	protected Logger logger = LoggerFactory.getLogger(AllocineController.class);
	@Autowired
	private AllocineService allocineService;

	@RolesAllowed({"batch"})
	@GetMapping("/byTitle")
	public ResponseEntity<List<FicheFilmRec>> getAllocineFicheFilmByTitle(@RequestParam(name = "title", required = false) String title,
																		  @RequestParam(name = "titleO", required = false) String titleO) {
		List<FicheFilm> l = allocineService.retrieveFicheFilmByTitle(title);
		List<FicheFilmRec> ll = new ArrayList<>();
		if(CollectionUtils.isNotEmpty(l)) {
			for(FicheFilm ficheFilm : l) {
				ll.add(convertToDto(ficheFilm));
			}
		}else {
			l = allocineService.retrieveFicheFilmByTitle(titleO);
			if(CollectionUtils.isNotEmpty(l)) {
				for(FicheFilm ficheFilm : l) {
					ll.add(convertToDto(ficheFilm));
				}
			}
		}
		// means we have not found the critique presse with the title and the original title
		// we are going to retrieve it directly on allocine and save it in database
		logger.info("getAllocineFicheFilmByTitle - title: {}, titleO: {}, found in database: {}", title, titleO, CollectionUtils.isNotEmpty(ll));
		if(CollectionUtils.isEmpty(ll)) {
			var res = allocineService.extractFicheFilm(title);
			logger.info("getAllocineFicheFilmByTitle - title: {}, titleO: {}, found on allocine: {}", title, titleO, res.isPresent());
            res.ifPresent(ficheFilm -> ll.add(convertToDto(ficheFilm)));
		}
		return ResponseEntity.ok(ll);
	}

	@RolesAllowed({"batch"})
	@GetMapping("/byId")
	public ResponseEntity<FicheFilmRec> getAllocineFicheFilmById(@RequestParam(name = "id") Integer id) {
		Optional<FicheFilm> ficheFilm = allocineService.retrieveFicheFilm(id);
        return ficheFilm.map(film -> ResponseEntity.ok(convertToDto(film))).orElseGet(() -> ResponseEntity.notFound().build());
    }
	private FicheFilmRec convertToDto(FicheFilm ficheFilm) {
		if(ficheFilm != null && ficheFilm.getId() != 0) {
            return FicheFilmRec.fromEntity(ficheFilm);
		}
		return null;
	}
	/*
	@GetMapping("/byFicheFilmId/{ficheFilmId}")
	public ResponseEntity<FicheFilm> getAllocineFicheFilmByFicheFilmId(@PathVariable("ficheFilmId")Integer ficheFilmId) {
		return ResponseEntity.ok(allocineService.retrievefindByFicheFilmId(ficheFilmId));
	}*/

	@PostMapping("/scraping-fichefilm")
	public ResponseEntity<Void> launchAllocineScrapingFicheFilm() {
		allocineService.scrapAllAllocineFicheFilmMultithreaded();
		return ResponseEntity.noContent().build();
	}
	
	@RolesAllowed("user")
	@GetMapping("/paginatedSarch")
	public ResponseEntity<Page<FicheFilmRec>> paginatedSarch(@RequestParam(name = "query", required = false)String query,
			@RequestParam(name = "offset", required = false)Integer offset,
			@RequestParam(name = "limit", required = false)Integer limit,
			@RequestParam(name = "sort", required = false)String sort){
		return ResponseEntity.ok(allocineService.paginatedSearch(query, offset, limit, sort));
	}
}
