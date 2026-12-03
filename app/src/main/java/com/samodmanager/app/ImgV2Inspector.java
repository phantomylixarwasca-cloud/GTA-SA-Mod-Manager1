package com.samodmanager.app;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, read-only reader for GTA San Andreas IMG v2 directory tables. */
final class ImgV2Inspector {
    private static final long SECTOR = 2048L;
    private static final long MAX_ENTRIES = 100000L;

    private ImgV2Inspector() {}

    static String inspect(java.io.InputStream source, long archiveBytes, int maxNames) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(source));
        byte[] header = new byte[8];
        try {
            in.readFully(header);
        } catch (EOFException e) {
            return "IMG: archivo demasiado pequeño para contener la cabecera.";
        }
        if (header[0] != 'V' || header[1] != 'E' || header[2] != 'R' || header[3] != '2') {
            return "IMG: firma distinta de VER2; no se interpreta.";
        }

        long count = u32(header, 4);
        long tableBytes = 8L + count * 32L;
        if (count > MAX_ENTRIES || tableBytes > archiveBytes || tableBytes < 8L) {
            return "IMG VER2: cabecera reconocida, pero tabla inválida o fuera de límites. Entradas declaradas: " + count;
        }

        Map<String, Integer> types = new LinkedHashMap<>();
        StringBuilder names = new StringBuilder();
        int invalidRanges = 0;
        int emptyNames = 0;
        int shown = 0;
        for (long i = 0; i < count; i++) {
            byte[] row = new byte[32];
            try {
                in.readFully(row);
            } catch (EOFException e) {
                return "IMG VER2: tabla truncada en la entrada " + i + " de " + count + ".";
            }

            long sectorOffset = u32(row, 0);
            int streamingSectors = u16(row, 4);
            int archiveSectors = u16(row, 6);
            int sectors = streamingSectors != 0 ? streamingSectors : archiveSectors;
            int end = 8;
            while (end < 32 && row[end] != 0) end++;
            String name = new String(row, 8, end - 8, StandardCharsets.ISO_8859_1).trim();
            if (name.isEmpty()) {
                emptyNames++;
                continue;
            }

            String type = category(name);
            types.put(type, types.getOrDefault(type, 0) + 1);

            long offsetBytes = sectorOffset * SECTOR;
            long dataBytes = (long) sectors * SECTOR;
            boolean rangeValid = offsetBytes >= tableBytes && offsetBytes <= archiveBytes
                    && dataBytes <= archiveBytes - offsetBytes;
            if (!rangeValid && sectors > 0) invalidRanges++;

            if (shown < Math.max(0, maxNames)) {
                shown++;
                names.append("\n  ").append(name);
                if (sectors > 0) {
                    names.append(" · ").append(dataBytes).append(" B");
                    if (!rangeValid) names.append(" · rango fuera de límites");
                } else {
                    names.append(" · tamaño de sector no indicado");
                }
            }
        }

        StringBuilder out = new StringBuilder();
        out.append("IMG VER2 válido · entradas declaradas: ").append(count).append("\n");
        out.append("Tabla: ").append(tableBytes).append(" bytes · sector: 2048 bytes\n");
        out.append("Tipos internos: ");
        if (types.isEmpty()) out.append("sin nombres reconocibles");
        else {
            boolean first = true;
            for (Map.Entry<String, Integer> e : types.entrySet()) {
                if (!first) out.append(" · ");
                first = false;
                out.append(e.getKey()).append(" ").append(e.getValue());
            }
        }
        out.append("\nEntradas sin nombre: ").append(emptyNames);
        out.append(" · rangos inválidos: ").append(invalidRanges);
        if (count > shown) out.append("\nListado limitado a ").append(shown).append(" nombres.");
        out.append(names);
        return out.toString();
    }

    /**
     * Returns bounded directory names for DFF/TXD/COL/IFP entries only.
     * It reads the IMG v2 directory table, never payload sectors.
     */
    static java.util.Set<String> readResourceNames(java.io.InputStream source,long archiveBytes) throws IOException {
        DataInputStream in=new DataInputStream(new BufferedInputStream(source));
        byte[] header=new byte[8];
        in.readFully(header);
        if(header[0]!='V'||header[1]!='E'||header[2]!='R'||header[3]!='2')
            throw new IOException("IMG sin firma VER2");
        long count=u32(header,4);
        long tableBytes=8L+count*32L;
        if(count>MAX_ENTRIES||tableBytes<8L||tableBytes>archiveBytes)
            throw new IOException("Tabla IMG fuera de límites");
        java.util.Set<String> names=new java.util.LinkedHashSet<>();
        for(long i=0;i<count;i++){
            byte[] row=new byte[32];
            in.readFully(row);
            long sectorOffset=u32(row,0);
            int streaming=u16(row,4);
            int stored=u16(row,6);
            int sectors=streaming!=0?streaming:stored;
            int end=8;
            while(end<32&&row[end]!=0)end++;
            if(end==8||sectors<=0)continue;
            String name=new String(row,8,end-8,StandardCharsets.ISO_8859_1).trim();
            if(name.isEmpty())continue;
            long offset=sectorOffset*SECTOR;
            long dataBytes=(long)sectors*SECTOR;
            if(offset<tableBytes||offset>archiveBytes||dataBytes>archiveBytes-offset)continue;
            String lower=name.toLowerCase(java.util.Locale.ROOT);
            if(lower.endsWith(".dff")||lower.endsWith(".txd")||
                lower.endsWith(".col")||lower.endsWith(".ifp"))names.add(name);
        }
        return names;
    }

    private static String category(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "(sin extensión)";
        switch (ext) {
            case "dff": return "DFF";
            case "txd": return "TXD";
            case "col": return "COL";
            case "ifp": return "IFP";
            case "ipl": return "IPL";
            case "ide": return "IDE";
            case "dat": return "DAT";
            case "cut": return "CUT";
            case "b": return "B";
            case "scm": return "SCM";
            default: return ext.toUpperCase(java.util.Locale.ROOT);
        }
    }

    private static int u16(byte[] b, int p) {
        return (b[p] & 255) | ((b[p + 1] & 255) << 8);
    }

    private static long u32(byte[] b, int p) {
        return ((long) b[p] & 255L)
                | (((long) b[p + 1] & 255L) << 8)
                | (((long) b[p + 2] & 255L) << 16)
                | (((long) b[p + 3] & 255L) << 24);
    }
}
