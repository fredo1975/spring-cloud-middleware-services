package fr.bluechipit.dvdtheque.batch.writer;

import enums.FilmOrigine;
import model.Film;
import model.Personne;
// commons-collections4 remplace commons-collections 3.x (CVE-2023-2976)
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFCell;
import org.apache.poi.xssf.streaming.SXSSFRow;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.ItemStreamException;
import org.springframework.batch.infrastructure.item.ItemStreamWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.core.env.Environment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.WritableResource;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

@Configuration
public class ExcelStreamFilmWriter implements ItemStreamWriter<Film> {
	protected Logger logger = LoggerFactory.getLogger(ExcelStreamFilmWriter.class);
	private static final String NEW_LINE_CHARACTER="\r\n";
	private SXSSFRow row;
	private SXSSFSheet sheet;
    private Integer currentRowNumber;
    private Integer currentColumnNumber;
    public static final String[] EXCEL_HEADER_TAB = new String[]{"Realisateur", "Titre", "Annee","Acteurs","Origine Film", "TMDB ID", "Vu","Date vu","Date insertion", "Zonedvd","Rippé","RIP Date","Dvd Format","Date Sortie DVD"};
    
	@Autowired
    protected Environment environment;
    public static final String EXCEL_DVD_FILE_PATH_EXPORT = "excel.dvd.file.path.export";
	private SXSSFWorkbook workBook;
    private WritableResource resource;
    
	public ExcelStreamFilmWriter() {
		
	}

	@Override
	public void open(@NonNull ExecutionContext executionContext) throws ItemStreamException {
		try {
			String fileName = environment.getRequiredProperty(
					EXCEL_DVD_FILE_PATH_EXPORT
			) + "ListeDvdExport-" + System.currentTimeMillis() + "-TOUS.xlsx";

			Path outputPath = Paths.get(fileName).toAbsolutePath();

			// Create parent directories if they don't exist
			Files.createDirectories(outputPath.getParent());

			this.resource = new FileSystemResource(outputPath);
			this.workBook = new SXSSFWorkbook(1);

			this.initSheet(this.workBook);

		} catch (IOException e) {
			throw new ItemStreamException("Unable to initialize Excel export", e);
		}
	}

	@Override
	public void update(@NonNull ExecutionContext executionContext) throws ItemStreamException {
		
	}

	@Override
	public void close() throws ItemStreamException {
		if (this.workBook == null) {
			return;
		}

		try {
			if (this.row != null) {
				try (BufferedOutputStream bos =
							 new BufferedOutputStream(resource.getOutputStream())) {

					this.workBook.write(bos);
					bos.flush();
				}
			}
		} catch (IOException ex) {
			throw new ItemStreamException("Error writing to output file", ex);
		} finally {
			try {
				this.workBook.close();
				this.workBook.dispose();
			} catch (IOException ex) {
				logger.error("Error closing Excel workbook", ex);
			}

			this.workBook = null;
			this.setRow(null);
		}
	}
	
	@Bean
    @Scope("prototype")
    public SXSSFWorkbook getWorkBook() {
    	return new SXSSFWorkbook(1);
    }
    public void initSheet(SXSSFWorkbook workBook) {
    	//this.workBook = workBook;
    	this.sheet = workBook.createSheet("Films");
        this.currentRowNumber = 0;
        this.currentColumnNumber = 0;
        this.createHeaderRow();
    }
    public Workbook createSheetFromByteArray(byte[] b) throws EncryptedDocumentException, IOException {
    	InputStream is = new ByteArrayInputStream(b);
    	return WorkbookFactory.create(is);
    }
    public Workbook createSheetFromFile(File f) throws EncryptedDocumentException, IOException {
    	return WorkbookFactory.create(f);
    }

	public void setRow(SXSSFRow row) {
		this.row = row;
	}
	public void createHeaderRow() {
    	addRow();
        for (String s : EXCEL_HEADER_TAB) {
            addCell(s);
        }
    }
	private void addRow() {
		this.row = this.sheet.createRow(currentRowNumber);
		this.currentRowNumber++;
		this.currentColumnNumber = 0;
    }
    private void addCell(String value) {
        SXSSFCell cell = this.row.createCell(currentColumnNumber);
        cell.setCellValue(value);
        this.currentColumnNumber++;
    }

    private String printPersonnes(final Set<Personne> personnes) {
		if (CollectionUtils.isNotEmpty(personnes)) {
			StringBuilder sb = new StringBuilder();
			personnes.forEach(real -> {
				sb.append(real.getNom()).append(",");
			});
			return StringUtils.chomp(sb.toString(), ",");
		}
		return StringUtils.EMPTY;
	}
    public void writeBook(Film film) {
        addRow();
        // 0
        addCell(printPersonnes(film.getRealisateur()));
        // 1
        addCell(film.getTitre());
        // 2
		addCell(film.getAnnee() != null ? film.getAnnee().toString() : "");
		// 3
        addCell(printPersonnes(film.getActeur()));
        // 4
        addCell(film.getOrigine()!=null?film.getOrigine().name():StringUtils.EMPTY);
        // 5
		addCell(film.getTmdbId() != null ? film.getTmdbId().toString() : "");
        // 6
        addCell(film.isVu()?"oui":"non");
		DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        // 7
        if(film.getDateVue() != null) {
        	addCell(film.getDateVue().format(formatter));
        }else {
        	addCell("");
        }
        // 8
        if(film.getDateInsertion() != null) {
            addCell(film.getDateInsertion().format(formatter));
        }else {
        	addCell("");
        }
        if(film.getDvd() != null) {
        	// 9
        	if(film.getDvd().getZone() != null && FilmOrigine.DVD.equals(film.getOrigine())) {
        		addCell(film.getDvd().getZone().toString());
        	}else {
        		addCell("");
        	}
        	
        	// 10
        	if(FilmOrigine.DVD.equals(film.getOrigine())) {
        		addCell(film.getDvd().isRipped()?"oui":"non");
        	}else {
            	addCell("");
            }
            
            // 11
            if(film.getDvd().isRipped() && film.getDvd().getDateRip() != null) {
                addCell(film.getDvd().getDateRip().format(formatter));
            }else {
            	addCell("");
            }
            // 12
            if(film.getDvd().getFormat() != null && FilmOrigine.DVD.equals(film.getOrigine())) {
            	addCell(film.getDvd().getFormat().name());
            }else {
            	addCell("");
            }
            // 13
            if(film.getDateSortieDvd() != null) {
                addCell(film.getDateSortieDvd().format(formatter));
            }else {
            	addCell("");
            }
        }
    }
    public SXSSFWorkbook createSXSSFWorkbookFromFilmList(List<Film> list) throws IOException {
    	SXSSFWorkbook workBook = new SXSSFWorkbook(1);
        try (workBook) {
            initSheet(workBook);
            setRow(null);
            for (Film film : list) {
                writeBook(film);
            }
        }
	    return workBook;
    }
    public byte[] createByteContentFromFilmList(List<Film> list) throws IOException {
    	byte[] excelContent;
        try (SXSSFWorkbook workBook = new SXSSFWorkbook(1)) {
            initSheet(workBook);
            setRow(null);
            for (Film film : list) {
                writeBook(film);
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            workBook.write(baos);
            excelContent = baos.toByteArray();
        }
	    return excelContent;
    }
    
    public String createCsvFromExcel(Workbook workBook) {
    	Sheet selSheet = workBook.getSheetAt(0);
    	StringBuilder sb = new StringBuilder();
        for (Row row : selSheet) {
            Iterator<Cell> cellIterator = row.cellIterator();
            boolean newLine = true;
            while (cellIterator.hasNext()) {
                Cell cell = cellIterator.next();
                if (newLine) {
                    newLine = false;
                } else {
                    sb.append(";");
                }
                switch (cell.getCellType()) {
                    case STRING:
                        sb.append(cell.getStringCellValue());
                        break;
                    case NUMERIC:
                        sb.append(cell.getNumericCellValue());
                        break;
                    case BOOLEAN:
                        sb.append(cell.getBooleanCellValue());
                        break;
                    default:
                }
            }
            sb.append(NEW_LINE_CHARACTER);
        }
        return sb.toString();
    }

	@Override
	public void write(Chunk<? extends Film> items) {
		for(Film film : items) {
			this.writeBook(film);
		}
	}
}
