package nz.motonz

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class MotionTest {
    private val origin=Geo(-37.2,174.9)
    private val points=List(301){Point(it.toDouble(),0.0)}
    private val road=Route("",origin,points.last().geo(origin),points,DoubleArray(points.size){it.toDouble()},listOf(Cue(300.0,"Finish",4)))

    @Test fun liveDisplayMovesBetweenOneSecondSamples(){
        val m=FollowMotion(road)
        m.report(0.0,72,0.0);m.frame(0.0)
        m.report(20.0,72,1.0)
        val pos=(0..60).map { i-> m.frame(1+i/60.0);m.distance }
        assertEquals(61,pos.distinct().size)
        assertTrue(pos.zipWithNext().all{it.first<=it.second})
        assertEquals(20.0,pos.last(),.001)
        m.frame(4.0)
        assertEquals(20.0,m.distance,.001)
        m.report(180.0,0,6.0)
        m.frame(6.0)
        assertEquals(180.0,m.distance,.001)
        m.report(181.0,0,7.0)
        m.frame(7.5)
        assertEquals(180.0,m.distance,.001)
    }

    @Test fun playbackIsIndependentOfRefreshRate(){
        fun play(fps:Int):Double{
            val sim=Playback(road,0.0)
            repeat(10*fps){sim.advance(1.0/fps)}
            return sim.distance
        }
        assertEquals(play(30),play(120),.55)
        assertTrue(play(60)>100)
    }

    @Test fun headingWrapUsesShortTurn(){
        assertEquals(.02,angleDiff(-PI+.01,PI-.01),1e-9)
    }

    @Test fun oppositeBendsReverseBothBankAndSteering(){
        for(sign in listOf(-1.0,1.0)){
            val ps=List(101){val t=it*.025;Point(sign*40*(1-cos(t)),-40*sin(t))}
            val bend=Route("",origin,ps.last().geo(origin),ps,DoubleArray(ps.size){it.toDouble()},listOf(Cue(100.0,"Finish",4)))
            val m=FollowMotion(bend)
            repeat(61){m.frame(it/60.0,20+it*.20,12.0)}
            assertTrue(sign*m.lean in .29.. .45)
            assertTrue(sign*m.steering>.01)
            repeat(90){m.frame(1.0+it/60.0,32.0,.0)}
            assertTrue(abs(m.lean)<.003)
        }
    }

    @Test fun articulatedVehiclePartsAndNormalsAreFinite(){
        for(mode in 1..5) {
            val bike=Motorcycle(mode)
            assertEquals((0..5).toSet(),bike.mesh.map { it.joint }.toSet())
            assertTrue(bike.mesh.all { f->listOf(f.a,f.b,f.c).all{it.dot(it).isFinite()} })
        }
    }

    @Test fun offlineCityMeshContainsDepthAndCameraRange(){
        Atlas(File("src/main/assets/nz.zip")).use{a->
            val r=Route.parse(a.data("ride0")!!.bufferedReader().use{it.readText()})
            val l=Landscape(r,0.0,a)
            assertTrue(l.batches.all{it.remaining()>300 && it.remaining()%30==0})
            assertTrue(l.streets.isNotEmpty())
            for(buf in l.batches)for(i in 0 until buf.limit())check(buf[i].isFinite())
            assertTrue(l.batches.sumOf{it.limit()*4}<16000000)
        }
    }
}
