package com.samodmanager.app;
interface IGameAccess {
    String diagnose(int userId, boolean writeTest) = 1;
    void destroy() = 16777114;
}
