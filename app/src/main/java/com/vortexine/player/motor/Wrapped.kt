package com.vortexine.player.motor

import java.util.Calendar
import java.util.TimeZone

/**
 * 6: «Tu 2026». Todo lo que escuchaste en el año (las mismas escuchas que «Tu resumen»: solo cuentan las de
 * verdad, 30 s o la mitad), por aparato. Funciones puras: se les pasan las escuchas y salen los números.
 */
object Wrapped {
    const val MINUTOS_MINIMOS = 60

    data class Cancion(val titulo: String, val artista: String, val ruta: String, val portada: String, val veces: Int, val minutos: Int)
    data class Artista(val artista: String, val portada: String, val minutos: Int)

    /**
     * `mesTop`: 1–12 (el mes con más minutos); `horaTop`: 0–23 (la hora con más minutos); `nocturno`: la mayoría
     * de lo que escuchaste fue de 20:00 a 5:00. Sin escuchas, todo en cero y listas vacías.
     */
    data class Resultado(
        val anio: Int, val minutos: Int, val dias: Int, val escuchas: Int,
        val topCanciones: List<Cancion>, val topArtistas: List<Artista>,
        val mesTop: Int, val minutosMesTop: Int, val horaTop: Int, val nocturno: Boolean,
    ) {
        /** ¿Hay suficiente para mostrar «Tu 2026»? (con menos de 60 minutos en el año, no sale) */
        val suficiente get() = minutos >= MINUTOS_MINIMOS
    }

    /** El año que toca mostrar: del 1 de diciembre al 31 de enero (en enero cuenta el año anterior); null el resto del año. */
    fun anioQueToca(ahora: Long = System.currentTimeMillis(), zona: TimeZone = TimeZone.getDefault()): Int? {
        val c = Calendar.getInstance(zona).apply { timeInMillis = ahora }
        return when (c.get(Calendar.MONTH)) {
            Calendar.DECEMBER -> c.get(Calendar.YEAR)
            Calendar.JANUARY -> c.get(Calendar.YEAR) - 1
            else -> null
        }
    }

    /** [desde, hasta) del año, en milisegundos y en la zona dada. */
    fun rangoDelAnio(anio: Int, zona: TimeZone = TimeZone.getDefault()): Pair<Long, Long> {
        fun inicio(a: Int) = Calendar.getInstance(zona).apply {
            clear(); set(a, Calendar.JANUARY, 1, 0, 0, 0)
        }.timeInMillis
        return inicio(anio) to inicio(anio + 1)
    }

    /** ¿Sale la tarjeta ahora? En su época y con 60 minutos o más. */
    fun sale(r: Resultado, ahora: Long = System.currentTimeMillis(), zona: TimeZone = TimeZone.getDefault()) =
        anioQueToca(ahora, zona) == r.anio && r.suficiente

    private val vacio = { anio: Int -> Resultado(anio, 0, 0, 0, emptyList(), emptyList(), 0, 0, 0, false) }

    /** Los números del año. `escuchas` puede traer de otros años: se descartan. `n`: cuántos van en los tops. */
    fun wrapped(escuchas: List<Escucha>, anio: Int, zona: TimeZone = TimeZone.getDefault(), n: Int = 5): Resultado {
        val (desde, hasta) = rangoDelAnio(anio, zona)
        val delAnio = escuchas.filter { it.cuando in desde until hasta }
        if (delAnio.isEmpty()) return vacio(anio)

        class Suma(val titulo: String, val artista: String, var ruta: String, var portada: String, var veces: Int = 0, var ms: Long = 0)
        val canciones = linkedMapOf<String, Suma>()
        val artistas = linkedMapOf<String, Suma>()
        val porMes = LongArray(12)
        val porHora = LongArray(24)
        val dias = HashSet<Int>()
        var total = 0L
        val cal = Calendar.getInstance(zona)
        for (e in delAnio) {
            cal.timeInMillis = e.cuando
            total += e.ms
            porMes[cal.get(Calendar.MONTH)] += e.ms
            porHora[cal.get(Calendar.HOUR_OF_DAY)] += e.ms
            dias += cal.get(Calendar.DAY_OF_YEAR)
            val artista = Coleccion.artistaPrincipal(e.artista)
            canciones.getOrPut(e.titulo.lowercase() + "|" + artista.lowercase()) { Suma(e.titulo, artista, e.uri, e.portada) }.run {
                veces++; ms += e.ms
                if (e.uri.isNotEmpty()) ruta = e.uri
                if (portada.isEmpty()) portada = e.portada
            }
            if (artista.isNotEmpty()) artistas.getOrPut(artista.lowercase()) { Suma("", artista, "", e.portada) }.run {
                veces++; ms += e.ms; if (portada.isEmpty()) portada = e.portada
            }
        }
        fun min(ms: Long) = Math.round(ms / 60_000.0).toInt()
        val topC = canciones.values.sortedWith(compareBy<Suma>({ -it.veces }, { -it.ms }, { it.titulo.lowercase() })).take(n)
            .map { Cancion(it.titulo, it.artista, it.ruta, it.portada, it.veces, min(it.ms)) }
        val topA = artistas.values.sortedWith(compareBy<Suma>({ -it.ms }, { -it.veces }, { it.artista.lowercase() })).take(n)
            .map { Artista(it.artista, it.portada, min(it.ms)) }
        val mes = porMes.indices.maxByOrNull { porMes[it] } ?: 0
        val hora = porHora.indices.maxByOrNull { porHora[it] } ?: 0
        val denoche = (20..23).sumOf { porHora[it] } + (0..4).sumOf { porHora[it] }
        return Resultado(anio, min(total), dias.size, delAnio.size, topC, topA, mes + 1, min(porMes[mes]), hora,
            nocturno = denoche * 2 > total)
    }

    /** Las canciones del «Tocar tu top 2026» (hasta 50): las rutas de lo más escuchado del año. */
    fun rutasDelTop(escuchas: List<Escucha>, anio: Int, zona: TimeZone = TimeZone.getDefault(), n: Int = 50): List<String> =
        wrapped(escuchas, anio, zona, n).topCanciones.map { it.ruta }.filter { it.isNotEmpty() }.distinct()
}
