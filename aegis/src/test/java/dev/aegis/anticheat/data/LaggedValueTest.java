package dev.aegis.anticheat.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LaggedValueTest {

    @Test
    void oldValueStaysPossibleUntilTheClientHasSeenTheChange() {
        LaggedValue value = new LaggedValue();
        value.sample(0.2, 100, 90);
        value.sample(0.1, 101, 91);
        assertEquals(0.2, value.max());
        assertEquals(0.1, value.min());
        value.sample(0.1, 110, 102);
        assertEquals(0.2, value.max());
        value.sample(0.1, 111, 103);
        assertEquals(0.1, value.max());
    }

    @Test
    void severalChangesInFlightKeepTheWholeRange() {
        LaggedValue value = new LaggedValue();
        value.sample(1.0, 100, 95);
        value.sample(3.0, 101, 96);
        value.sample(2.0, 102, 97);
        assertEquals(3.0, value.max());
        assertEquals(1.0, value.min());
    }
}
