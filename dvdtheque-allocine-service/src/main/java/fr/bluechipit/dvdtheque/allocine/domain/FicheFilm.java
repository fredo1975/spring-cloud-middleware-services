package fr.bluechipit.dvdtheque.allocine.domain;

import jakarta.persistence.*;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(
		name = "fichefilm",
		uniqueConstraints = @UniqueConstraint(
				name = "uk_fichefilm_allocine_film_id",
				columnNames = "allocine_film_id"
		)
)
public class FicheFilm implements Serializable{
	@Serial
    private static final long serialVersionUID = -897598306740993505L;

	@Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

	@Column(name="allocine_film_id")
	private Long allocineFilmId;

	@Column(name="url")
	private String url;

	@Column(name="page_number")
	private int pageNumber;

	@Column(name="title")
	private String title;

	@OneToMany(mappedBy = "ficheFilm",cascade = CascadeType.ALL, orphanRemoval = true)
	private Set<CritiquePresse> critiquePresse = new HashSet<>();

	@Column(name="creation_date")
	private LocalDateTime creationDate;

	public LocalDateTime getCreationDate() {
		return creationDate;
	}

	public FicheFilm() {
		super();
	}
	public FicheFilm(String title,Long allocineFilmId, String url,int pageNumber) {
		super();
		this.title = title;
		this.allocineFilmId = allocineFilmId;
		this.url = url;
		this.pageNumber = pageNumber;
		this.creationDate = LocalDateTime.now();
	}
	
	public Long getId() {
		return id;
	}
	public void setId(Long id) {
		this.id = id;
	}
	public Long getAllocineFilmId() {
		return allocineFilmId;
	}
	public void setAllocineFilmId(Long allocineFilmId) {
		this.allocineFilmId = allocineFilmId;
	}
	public String getUrl() {
		return url;
	}
	public void setUrl(String url) {
		this.url = url;
	}
	public int getPageNumber() {
		return pageNumber;
	}
	public void setPageNumber(int pageNumber) {
		this.pageNumber = pageNumber;
	}
	public String getTitle() {
		return title;
	}
	public void setTitle(String title) {
		this.title = title;
	}
	
	public Set<CritiquePresse> getCritiquePresse() {
		return critiquePresse;
	}

	public void addCritiquePresse(CritiquePresse critique) {
		if (critique == null) {
			return;
		}
		this.critiquePresse.add(critique);
		if (critique.getFicheFilm() != this) {
			critique.setFicheFilm(this);
		}
	}

	public void removeCritiquePresse(CritiquePresse critique) {
		if (critique == null) {
			return;
		}
		this.critiquePresse.remove(critique);
		if (critique.getFicheFilm() == this) {
			critique.setFicheFilm(null);
		}
	}

	public void setCritiquePresse(Set<CritiquePresse> critiquePresse) {
		this.critiquePresse.clear();
		if (critiquePresse != null) {
			for (CritiquePresse critique : critiquePresse) {
				addCritiquePresse(critique);
			}
		}
	}

	@Override
	public int hashCode() {
		return Objects.hash(allocineFilmId);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (obj == null)
			return false;
		if (getClass() != obj.getClass())
			return false;
		FicheFilm other = (FicheFilm) obj;
		return Objects.equals(allocineFilmId, other.allocineFilmId);
	}

	@Override
	public String toString() {
		return "FicheFilm [id=" + id + ", allocineFilmId=" + allocineFilmId + ", url=" + url + ", pageNumber="
				+ pageNumber + ", title=" + title + ", critiquePresse=" + critiquePresse + ", creationDate="
				+ creationDate + "]";
	}
}
