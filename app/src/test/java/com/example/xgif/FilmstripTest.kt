package com.example.xgif
import org.junit.Test
import org.junit.Assert.assertEquals

class FilmstripTest {
    @Test fun endpointsStayIndependent() {
        assertEquals(0 to 700, Cut.move(1000,200,700,true,-10))
        assertEquals(200 to 1000,Cut.move(1000,200,700,false,1100))
        assertEquals(699 to 700,Cut.move(1000,200,700,true,920))
        assertEquals(200 to 201,Cut.move(1000,200,700,false,19))
        assertEquals(0 to 1,Cut.move(1,0,1,false,0))
    }
}
