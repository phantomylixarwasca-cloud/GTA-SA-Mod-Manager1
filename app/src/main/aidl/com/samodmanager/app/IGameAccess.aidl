package com.samodmanager.app;
import android.os.ParcelFileDescriptor;
interface IGameAccess {
    String diagnose(int userId, boolean writeTest) = 1;
    String scanObb(int userId) = 2;
    String loaderStatus(int userId) = 3;
    String installGraphics(int userId, in ParcelFileDescriptor stream) = 4;
    String rollbackGraphics(int userId, String token) = 5;
    void destroy() = 16777114;
}
