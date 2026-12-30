package fr.bluechipit.dvdtheque.allocine.model;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public class FicheFilmDto {
	private Long id;
	private Long allocineFilmId;
	private String url;
	private int pageNumber;
	private String title;
	private Set<CritiquePresseDto> critiquePresse = new HashSet<>();

	public FicheFilmDto() {
		super();
	}

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public Set<CritiquePresseDto> getCritiquePresse() {
		return critiquePresse;
	}

	public void setCritiquePresse(Set<CritiquePresseDto> critiquePresse) {
		this.critiquePresse = critiquePresse;
	}

	@Override
	public int hashCode() {
		return Objects.hash(id);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (obj == null || getClass() != obj.getClass()) {
			return false;
		}
		FicheFilmDto other = (FicheFilmDto) obj;
		return Objects.equals(id, other.id);
	}

	@Override
	public String toString() {
		return "FicheFilmDto [id=" + id + ", allocineFilmId=" + allocineFilmId + ", url=" + url + ", pageNumber="
				+ pageNumber + ", title=" + title + ", critiquePresse=" + critiquePresse + "]";
	}
}