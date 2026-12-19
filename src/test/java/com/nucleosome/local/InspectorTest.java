package com.nucleosome.local;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InspectorTest {
    @Test void detectsFourTypes(){
        assertEquals(4,Inspector.scan("sample@example.invalid 010-0000-0000 990101-1234567 0000 1111 2222 3333").size());
    }
    @Test void ordinaryNumbers(){
        assertTrue(Inspector.scan("2026-12-19 @local 010-21 1234-1234 999999-9999999 42").isEmpty());
    }
    @Test void knownFalsePositive(){
        assertTrue(Inspector.scan("주문 코드 0000-1111-2222-3333").containsKey("카드번호 후보"));
    }
    @Test void invalidFormats(){
        assertThrows(Exception.class,()->Inspector.inspect("pdf",new byte[16]));
        assertThrows(Exception.class,()->Inspector.inspect("txt",new byte[]{(byte)255}));
        assertThrows(Exception.class,()->Inspector.inspect("txt",new byte[Inspector.LIMIT+1]));
    }
}
