package fshmn.lab.client.gui;

import fshmn.lab.client.TablePrinter;
import fshmn.lab.common.Message;

import javax.swing.table.AbstractTableModel;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Model tabele mbi një listë mesazhesh JSON nga serveri; çdo kolonë di si të shfaqet (tekst, datë, status…). */
final class MessageTableModel extends AbstractTableModel {

    enum Kind { TEXT, STRONG, ID, NUM, DATE, TAG, AUTO }

    /** Përshkrimi i një kolone: çelësi në JSON, titulli, lloji, konteksti i statusit dhe gjerësia e preferuar. */
    record Col(String key, String header, Kind kind, String context, int width) {
    }

    static Col text(String key, String header) {
        return new Col(key, header, Kind.TEXT, null, 0);
    }

    static Col text(String key, String header, int width) {
        return new Col(key, header, Kind.TEXT, null, width);
    }

    static Col strong(String key, String header) {
        return new Col(key, header, Kind.STRONG, null, 170);
    }

    static Col id(String key) {
        return new Col(key, "#", Kind.ID, null, 50);
    }

    static Col num(String key, String header) {
        return new Col(key, header, Kind.NUM, null, 0);
    }

    static Col date(String key, String header) {
        return new Col(key, header, Kind.DATE, null, 158);
    }

    static Col tag(String key, String header) {
        return new Col(key, header, Kind.TAG, null, 130);
    }

    static Col tag(String key, String header, String context) {
        return new Col(key, header, Kind.TAG, context, 130);
    }

    private static final Pattern ISO_DT = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?");

    private final Col[] cols;
    private List<Message> rows = new ArrayList<>();

    MessageTableModel(Col... cols) {
        this.cols = cols;
    }

    /** Konstruktor i thjeshtë për raportet: kolonat formatohen automatikisht. */
    MessageTableModel(String[] keys, String[] headers) {
        this.cols = new Col[keys.length];
        for (int i = 0; i < keys.length; i++) {
            cols[i] = new Col(keys[i], headers[i], Kind.AUTO, null,
                    java.util.Set.of("lab", "type", "fullName").contains(keys[i]) ? 160 : 0);
        }
    }

    void setRows(List<Message> rows) {
        this.rows = new ArrayList<>(rows);
        fireTableDataChanged();
    }

    List<Message> rows() {
        return rows;
    }

    Message rowAt(int modelRow) {
        return rows.get(modelRow);
    }

    Col column(int i) {
        return cols[i];
    }

    String[] keys() {
        String[] k = new String[cols.length];
        for (int i = 0; i < cols.length; i++) {
            k[i] = cols[i].key();
        }
        return k;
    }

    String[] headers() {
        String[] h = new String[cols.length];
        for (int i = 0; i < cols.length; i++) {
            h[i] = cols[i].header();
        }
        return h;
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return cols.length;
    }

    @Override
    public String getColumnName(int column) {
        return cols[column].header();
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return switch (cols[column].kind()) {
            case NUM, ID -> Double.class;
            case DATE -> LocalDateTime.class;
            default -> Object.class;
        };
    }

    /** Vlerat kthehen në llojin e duhur që renditja (klikimi te titulli) të jetë e saktë. */
    @Override
    public Object getValueAt(int row, int column) {
        Col c = cols[column];
        Object v = rows.get(row).get(c.key());
        return switch (c.kind()) {
            case NUM, ID -> v instanceof Number n ? n.doubleValue() : null;
            case DATE -> v != null && ISO_DT.matcher(v.toString()).matches() ? LocalDateTime.parse(v.toString()) : null;
            case TAG -> v == null ? null : v.toString();
            case AUTO -> v instanceof Number ? v : TablePrinter.format(v);
            default -> v == null ? null : v.toString();
        };
    }
}
