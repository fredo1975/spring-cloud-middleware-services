package fr.bluechipit.dvdtheque.allocine.model;

import java.util.Objects;

public class CritiquePresseDto {
    private Long id;
    private String newsSource;
    private Double rating;
    private String body;
    private String author;

    public CritiquePresseDto() {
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
        this.newsSource = newsSource;
    }

    public Double getRating() {
        return rating;
    }

    public String getBody() {
        return body;
    }

    public String getAuthor() {
        return author;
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
        CritiquePresseDto other = (CritiquePresseDto) obj;
        return Objects.equals(id, other.id);
    }

    @Override
    public String toString() {
        return "CritiquePresseDto [id=" + id + ", newsSource=" + newsSource + ", rating=" + rating + ", body=" + body
                + ", author=" + author + "]";
    }
}