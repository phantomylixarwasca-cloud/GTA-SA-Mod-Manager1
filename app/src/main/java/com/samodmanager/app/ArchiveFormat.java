package com.samodmanager.app;

import java.util.Locale;

final class ArchiveFormat {
    enum Kind { ZIP, RAR, UNSUPPORTED }

    private ArchiveFormat() {}

    static Kind fromName(String name) {
        if (name == null) return Kind.UNSUPPORTED;
        String n = name.trim().toLowerCase(Locale.ROOT);
        if (n.endsWith(".zip")) return Kind.ZIP;
        if (n.endsWith(".rar")) return Kind.RAR;
        return Kind.UNSUPPORTED;
    }
}
