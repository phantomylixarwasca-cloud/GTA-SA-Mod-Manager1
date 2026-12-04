package com.samodmanager.app;

import java.io.File;

/** Minimal staging type for the standalone JVM resolver tests. Not part of the Android app. */
final class ModPackInstaller {
    static final class StagedItem {
        final ModPackInstallPlan.InstallItem item;
        final File stagedFile;
        StagedItem(ModPackInstallPlan.InstallItem item, File stagedFile) {
            this.item = item;
            this.stagedFile = stagedFile;
        }
    }
}
