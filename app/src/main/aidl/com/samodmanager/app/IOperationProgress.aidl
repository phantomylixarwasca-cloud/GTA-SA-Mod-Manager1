package com.samodmanager.app;
oneway interface IOperationProgress {
    void update(String phase, long done, long total);
}
