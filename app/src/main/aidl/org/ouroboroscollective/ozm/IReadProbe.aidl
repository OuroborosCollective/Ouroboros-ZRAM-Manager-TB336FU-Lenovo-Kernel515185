package org.ouroboroscollective.ozm;

interface IReadProbe {
    String readMemory() = 1;
    String readIdentity() = 2;
    String readZram() = 3;
    void destroy() = 16777114;
}
