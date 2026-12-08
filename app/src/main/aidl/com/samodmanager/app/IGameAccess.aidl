package com.samodmanager.app;
import android.os.ParcelFileDescriptor;
import com.samodmanager.app.IOperationProgress;
interface IGameAccess {
    String diagnose(int userId, boolean writeTest) = 1;
    String scanObb(int userId) = 2;
    String loaderStatus(int userId) = 3;
    String installGraphics(int userId, in ParcelFileDescriptor stream, IOperationProgress progress) = 4;
    String rollbackGraphics(int userId, String token, IOperationProgress progress) = 5;
    String auditCleoPack(int userId) = 6;
    void destroy() = 16777114;
}
