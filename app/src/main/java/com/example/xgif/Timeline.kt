package com.example.xgif

import kotlin.math.*

internal object Timeline {
    fun parse(raw:String):Int {
        val parts=raw.trim().split(':')
        if(parts.size !in 1..2) return -1
        val min=if(parts.size==2) parts.first().toIntOrNull() ?: return -1 else 0
        val tail=parts.last()
        if(min !in 0..1440 || !Regex("[0-9]{1,5}([.][0-9]{0,3})?").matches(tail)) return -1
        val s=tail.substringBefore('.').toInt()
        if(parts.size==2 && s>=60) return -1
        return (min*60000+s*1000+tail.substringAfter('.', "").padEnd(3,'0').toInt()).takeIf{it<=86400000} ?: -1
    }
    fun move(total:Int,a:Int,b:Int,delta:Int):Pair<Int,Int> {
        val shift=delta.coerceIn(-a,total-b)
        return a+shift to b+shift
    }
    fun window(total:Int,span:Double,anchor:Double,fraction:Double):Pair<Double,Double> {
        val size=span.coerceIn(min(200,total).toDouble(),total.toDouble())
        return (anchor-size*fraction).coerceIn(0.0,total-size) to size
    }
    fun adjacent(points:Iterable<Int>,at:Int,forward:Boolean):Int? =
        if(forward) points.filter{it>at}.minOrNull() else points.filter{it<at}.maxOrNull()
}

internal class EditStack<T> {
    private val past=mutableListOf<T>()
    private val future=mutableListOf<T>()
    fun clear(){ past.clear(); future.clear() }
    fun record(before:T,after:T){
        if(before==after) return
        if(past.size>=60) past.removeAt(0)
        past.add(before)
        future.clear()
    }
    fun jump(now:T,redo:Boolean):T? {
        val target=(if(redo) future else past).removeLastOrNull() ?: return null
        (if(redo) past else future).add(now)
        return target
    }
}
