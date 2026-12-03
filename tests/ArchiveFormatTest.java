package com.samodmanager.app;

public class ArchiveFormatTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(ArchiveFormat.fromName("vehicle_pack.zip") == ArchiveFormat.Kind.ZIP, "ZIP");
        check(ArchiveFormat.fromName("vehicle_pack.RAR") == ArchiveFormat.Kind.RAR, "RAR uppercase");
        check(ArchiveFormat.fromName("mods.rar") == ArchiveFormat.Kind.RAR, "RAR");
        check(ArchiveFormat.fromName("mods.7z") == ArchiveFormat.Kind.UNSUPPORTED, "7Z not yet supported");
        check(ArchiveFormat.fromName(null) == ArchiveFormat.Kind.UNSUPPORTED, "null");
        System.out.println("5 archive format cases passed");
    }
}
