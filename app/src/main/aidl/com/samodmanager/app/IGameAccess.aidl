package com.samodmanager.app;
interface IGameAccess {
    String diagnose(int userId, boolean writeTest) = 1;
    String scanObb(int userId) = 2;
    void destroy() = 16777114;
}
