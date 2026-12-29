package io.github.nycerozz.vader4;

interface IPadService {
    // Número reservado pelo Shizuku para encerrar o serviço.
    void destroy() = 16777114;

    void setConfig(in byte[] config) = 1;
    int state() = 2;
    String problem() = 3;
    long[] record() = 4;
}
