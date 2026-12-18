package com.mahlin.crypto;
import org.junit.Test;
import static org.junit.Assert.*;
public class ChartMathTest {
    @Test public void fitsSmallAndLargePriceLabels(){
        assertEquals("0.00001234",ChartMath.axis(.00001234,.0000001));
        assertEquals("43521.3",ChartMath.axis(43521.3,1));
        assertNotEquals(ChartMath.axis(.00001531,.00000001),ChartMath.axis(.00001532,.00000001));
    }
    @Test public void touchClampedToVisibleWindow(){
        assertEquals(10,ChartMath.selectedAt(-20,5,205,10,30));
        assertEquals(20,ChartMath.selectedAt(105,5,205,10,30));
        assertEquals(29,ChartMath.selectedAt(300,5,205,10,30));
    }
    @Test public void priceMappingAndFlatRange(){
        assertEquals(200f,ChartMath.priceY(1,1,2,20,200),.001f);
        assertEquals(20f,ChartMath.priceY(2,1,2,20,200),.001f);
        assertEquals(110f,ChartMath.priceY(2,2,2,20,200),.001f);
    }
}
