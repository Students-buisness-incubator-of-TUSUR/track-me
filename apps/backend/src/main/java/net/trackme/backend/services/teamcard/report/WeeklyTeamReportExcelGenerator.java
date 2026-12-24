package net.trackme.backend.services.teamcard.report;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import net.trackme.backend.services.teamcard.WeeklyTeamReports.Kind;
import org.apache.commons.csv.CSVFormat;
import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

public final class WeeklyTeamReportExcelGenerator {
    private static final CSVFormat ARCHIVE_FORMAT = CSVFormat.DEFAULT.builder().setDelimiter(';').get();

    private WeeklyTeamReportExcelGenerator() {
    }

    public static byte[] generate(String csv, Kind kind) {
        boolean lowGrade = kind == Kind.LOW_GRADE;
        var title = lowGrade ? "Команды с низким рейтингом" : "Команды с пропущенными встречами";
        try (var parser = ARCHIVE_FORMAT.parse(new StringReader(csv.startsWith("\uFEFF")
                     ? csv.substring(1) : csv));
             var workbook = new SXSSFWorkbook(500);
             var output = new ByteArrayOutputStream()) {
            var records = parser.iterator();
            var headers = records.next();
            var sheet = workbook.createSheet("Еженедельная сводка");
            sheet.trackAllColumnsForAutoSizing();
            var styles = new TeamCardsReportExcelGenerator.Styles(workbook);

            var titleRow = sheet.createRow(0);
            titleRow.setHeightInPoints(28);
            var titleCell = titleRow.createCell(0);
            titleCell.setCellValue(title);
            titleCell.setCellStyle(styles.title);
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, headers.size() - 1));

            var headerRow = sheet.createRow(1);
            headerRow.setHeightInPoints(20);
            for (int column = 0; column < headers.size(); column++) {
                var cell = headerRow.createCell(column);
                cell.setCellValue(headers.get(column));
                cell.setCellStyle(styles.header);
            }

            int rowIndex = 2;
            while (records.hasNext()) {
                var record = records.next();
                var row = sheet.createRow(rowIndex++);
                row.setHeightInPoints(18);
                for (int column = 0; column < record.size(); column++) {
                    writeCell(row.createCell(column), record.get(column), lowGrade, styles);
                }
            }

            for (int column = 0; column < headers.size(); column++) {
                sheet.autoSizeColumn(column);
                sheet.setColumnWidth(column, Math.min(sheet.getColumnWidth(column) + 1024, 255 * 256));
            }
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException("Не удалось сформировать еженедельную сводку", exception);
        }
    }

    private static void writeCell(Cell cell, String value, boolean lowGrade,
            TeamCardsReportExcelGenerator.Styles styles) {
        int column = cell.getColumnIndex();
        if (column == 3 && value.matches("\\d+(?:\\.\\d+)?")) {
            cell.setCellValue(Double.parseDouble(value));
            cell.setCellStyle(lowGrade ? styles.number : styles.integer);
            return;
        }

        cell.setCellValue(value);
        cell.setCellStyle(styles.text);
        if (column >= 4 && (value.startsWith("https://") || value.startsWith("http://"))) {
            var link = cell.getSheet().getWorkbook().getCreationHelper().createHyperlink(HyperlinkType.URL);
            link.setAddress(value);
            cell.setHyperlink(link);
        }
    }
}
