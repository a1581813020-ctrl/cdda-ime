package com.cdda.floatingkeyboard;

interface IKeyInjector {
    void destroy() = 16777114;
    void injectKey(int action, int keyCode, int metaState) = 1;
}
