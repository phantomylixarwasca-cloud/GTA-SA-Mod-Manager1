package com.samodmanager.app;

import android.os.Binder;
import android.os.Process;

public final class GameAccessService extends IGameAccess.Stub {
    public GameAccessService() {}
    @Override public String diagnose(int userId, boolean writeTest) {
        if (userId < 0 || userId != Binder.getCallingUid()/100000)
            throw new SecurityException("Perfil de Android no autorizado");
        return StorageProbe.diagnose(userId, writeTest, "Shizuku UID "+Process.myUid());
    }
    @Override public String scanObb(int userId) {
        if (userId < 0 || userId != Binder.getCallingUid()/100000)
            throw new SecurityException("Perfil de Android no autorizado");
        return StorageProbe.scanObb(userId);
    }
    @Override public void destroy(){System.exit(0);}
}
