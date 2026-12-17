package com.cummins.cotrack.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Import CSV into the same validator as the Excel template. Formulas remain text. */
final class MarksCsv {
    static XSSFWorkbook read(InputStream input) throws IOException {
        var book = new XSSFWorkbook();
        try {
            var sheet=book.createSheet("Marks");
            var in=new PushbackReader(new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8.newDecoder())),1);
            var field=new StringBuilder();
            int rowIndex=0,col=0;
            boolean quoted=false,closed=false,touched=false;
            var row=sheet.createRow(rowIndex);
            int c=in.read();
            if(c!=0xfeff && c!=-1)in.unread(c);
            while((c=in.read())!=-1) {
                if(quoted) {
                    if(c=='"') {
                        int n=in.read();
                        if(n=='"')field.append('"');
                        else { quoted=false; closed=true; if(n!=-1)in.unread(n); }
                    } else field.append((char)c);
                } else if(c==','||c=='\r'||c=='\n') {
                    if(col>=128)throw new IOException("Too many CSV columns (maximum 128)");
                    write(row,col++,field.toString());
                    field.setLength(0); closed=false; touched=false;
                    if(c!=',') {
                        if(c=='\r'){int n=in.read();if(n!=-1&&n!='\n')in.unread(n);}
                        if(++rowIndex>3003)throw new IOException("Too many CSV rows (maximum 3,000 students)");
                        row=sheet.createRow(rowIndex); col=0;
                    }
                } else if(c=='"'&&!closed&&field.isEmpty()&&!touched) {
                    quoted=true; touched=true;
                } else if(c=='"'||closed)throw new IOException("Invalid quoting in CSV row "+(rowIndex+1));
                else { field.append((char)c); touched=true; }
                if(field.length()>2048)throw new IOException("CSV cell exceeds 2,048 characters");
            }
            if(quoted)throw new IOException("Unclosed quoted CSV field");
            if(touched || closed || col>0) {
                if(col>=128)throw new IOException("Too many CSV columns (maximum 128)");
                write(row,col,field.toString());
            } else sheet.removeRow(row);
            return book;
        } catch (IOException | RuntimeException e) {
            try {book.close();} catch (IOException close) {e.addSuppressed(close);}
            throw e;
        }
    }
    private static void write(org.apache.poi.ss.usermodel.Row row,int col,String value) {
        var cell=row.createCell(col);
        if(col>=2) {
            try {
                double n=Double.parseDouble(value.trim());
                if(Double.isFinite(n)) {cell.setCellValue(n);return;}
            } catch(NumberFormatException ignored) {}
        }
        cell.setCellValue(value);
    }
    private MarksCsv(){}
}
