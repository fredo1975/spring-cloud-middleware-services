package fr.bluechipit.dvdtheque.allocine.domain;

import jakarta.persistence.*;

import java.io.Serial;
import java.io.Serializable;
import java.util.Locale;
import java.util.Objects;

@Entity
@Table(
		name = "critiquepresse",
		uniqueConstraints = @UniqueConstraint(
				name = "uk_critiquepresse_film_news_source_author",
				columnNames = {"fiche_film_id", "news_source", "author"}
		)
)
public class CritiquePresse implements Serializable {
	@Serial
    private static final long serialVersionUID = -5043813433232666154L;

	public static final String UNKNOWN_AUTHOR = "Inconnu";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "news_source")
	private String newsSource;

	@Column(name = "rating")
	private Double rating;

	@Column(name = "body", columnDefinition = "TEXT")
	private String body;

	@Column(name = "author")
	private String author;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "fiche_film_id")
	private FicheFilm ficheFilm;

	public CritiquePresse() {
		super();
	}

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getNewsSource() {
		return newsSource;
	}

	public void setNewsSource(String newsSource) {
		this.newsSource = normalizeText(newsSource);
	}

	public Double getRating() {
		return rating;
	}

	public void setRating(Double rating) {
		this.rating = rating;
	}

	public String getBody() {
		return body;
	}

	public void setBody(String body) {
		this.body = body;
	}

	public String getAuthor() {
		return author;
	}

	public void setAuthor(String author) {
		this.author = normalizeAuthor(author);
	}

	public FicheFilm getFicheFilm() {
		return ficheFilm;
	}

	public void setFicheFilm(FicheFilm ficheFilm) {
		this.ficheFilm = ficheFilm;
	}

	@PrePersist
	@PreUpdate
	void normalizeBeforePersist() {
		this.newsSource = normalizeText(this.newsSource);
		this.author = normalizeAuthor(this.author);
	}

	private static String normalizeText(String value) {
		if (value == null) {
			return null;
		}
		String collapsed = value.replace('\u00A0', ' ')
				.trim()
				.replaceAll("\\s+", " ");
		return collapsed.isEmpty() ? null : collapsed;
	}

	private static String normalizeAuthor(String value) {
		String cleaned = normalizeText(value);
		if (cleaned == null || cleaned.equals("...") || cleaned.equals("-")) {
			return UNKNOWN_AUTHOR;
		}
		return cleaned;
	}

	private static String keyPart(String value) {
		String cleaned = normalizeText(value);
		return cleaned == null ? null : cleaned.toLowerCase(Locale.ROOT);
	}

	@Override
	public int hashCode() {
		return Objects.hash(keyPart(newsSource), keyPart(author));
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof CritiquePresse other)) {
			return false;
		}
		return Objects.equals(keyPart(this.newsSource), keyPart(other.newsSource))
				&& Objects.equals(keyPart(this.author), keyPart(other.author));
	}

	@Override
	public String toString() {
		return "CritiquePresse [id=" + id + ", newsSource=" + newsSource + ", rating=" + rating
				+ ", body=" + body + ", author=" + author + "]";
	}
}