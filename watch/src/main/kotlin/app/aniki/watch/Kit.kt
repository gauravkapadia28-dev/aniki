package app.aniki.watch

import android.content.Context
import dalvik.system.DexClassLoader
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Samsung's sensor kit, which alone gives single heartbeats, sweat response and skin temperature.
 *
 * Its licence doesn't allow passing it on, so it is not part of this app. The owner fetches it from Samsung,
 * a script puts it on the watch, and it is reached here by the names of its classes. Without it, or when
 * Samsung changes it, everything else goes on.
 */
class Kit private constructor(private val loader: ClassLoader) {
    /** One reading. [value] gives null for what this reading doesn't have. */
    class Reading(val t: Long, val value: (key: String) -> Any?)

    interface Listener {
        fun ready(types: List<String>)
        fun ended(why: String)
    }

    private var service: Any? = null
    private val trackers = ArrayList<Any>()
    private val asking = AtomicBoolean(false)

    /** Connects to Samsung's service on the watch. Answers come on whatever thread Samsung chooses. */
    fun connect(context: Context, listener: Listener) {
        val connection = type("ConnectionListener")
        val handler = answer { method, args ->
            when (method.name) {
                "onConnectionSuccess" -> listener.ready(runCatching { types() }.getOrDefault(emptyList()))
                "onConnectionEnded" -> listener.ended("the connection ended")
                "onConnectionFailed" -> listener.ended(failure(args.firstOrNull()))
            }
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(connection), handler)
        val made = type("HealthTrackingService").getConstructor(connection, Context::class.java).newInstance(proxy, context.applicationContext)
        service = made
        made.call("connectService")
    }

    /** The kinds of reading this watch offers, by Samsung's names. */
    private fun types(): List<String> {
        val capability = service!!.call("getTrackingCapability") ?: return emptyList()
        return (capability.call("getSupportHealthTrackerTypes") as? List<*>).orEmpty().map { it.toString() }
    }

    /** Begins to listen to readings of [kind], such as `HEART_RATE_CONTINUOUS`. The keys of a reading come from [set], such as `HeartRateSet`. */
    fun listen(kind: String, set: String, heard: (List<Reading>) -> Unit, failed: (String) -> Unit) {
        val kinds = type("data.HealthTrackerType")
        val wanted = kinds.enumConstants!!.first { (it as Enum<*>).name == kind }
        val tracker = service!!.javaClass.getMethod("getHealthTracker", kinds).open().run { invoking { invoke(service, wanted) } }!!
        val keys = type("data.ValueKey\$$set")
        val keyType = type("data.ValueKey")
        val point = type("data.DataPoint")
        val value = point.getMethod("getValue", keyType).open()
        val time = point.getMethod("getTimestamp").open()
        val listenerType = type("HealthTracker\$TrackerEventListener")
        val handler = answer { method, args ->
            when (method.name) {
                "onDataReceived" -> heard((args[0] as List<*>).map { p -> Reading(time.invoke(p) as Long) { key -> runCatching { value.invoke(p, keys.getField(key).get(null)) }.getOrNull() } })
                "onError" -> failed(args.firstOrNull().toString())
            }
        }
        tracker.javaClass.getMethod("setEventListener", listenerType).open().run { invoking { invoke(tracker, Proxy.newProxyInstance(loader, arrayOf(listenerType), handler)) } }
        trackers += tracker
    }

    /**
     * Asks for what the watch is still holding back. Samsung's call can hang until the next readings are due,
     * minutes later, so it gets a thread of its own, and one question at a time is enough.
     */
    fun flush() {
        if (!asking.compareAndSet(false, true)) return
        val asked = trackers.toList()
        thread(name = "kit-flush", isDaemon = true) {
            asked.forEach { runCatching { it.call("flush") } }
            asking.set(false)
        }
    }

    fun close() {
        trackers.forEach { runCatching { it.call("unsetEventListener") } }
        trackers.clear()
        runCatching { service?.call("disconnectService") }
        service = null
    }

    private fun type(name: String): Class<*> = Class.forName("$HOME.$name", true, loader)

    private fun failure(exception: Any?): String {
        val code = exception?.let { runCatching { it.call("getErrorCode") }.getOrNull() } ?: return "it refused without a reason"
        val name = exception.javaClass.fields.firstOrNull { it.type == Int::class.javaPrimitiveType && runCatching { it.get(null) }.getOrNull() == code }?.name
        return "it refused: ${name?.lowercase()?.replace('_', ' ') ?: "code $code"}"
    }

    companion object {
        private const val HOME = "com.samsung.android.service.health.tracking"
        private const val FILE = "kit.jar"

        /** Where the script may leave the kit: the app's own shared folder, or the shell's. */
        private fun places(context: Context) = listOfNotNull(context.getExternalFilesDir(null)?.let { File(it, FILE) }, File("/data/local/tmp/aniki-$FILE"))

        fun present(context: Context): Boolean = builtIn() || places(context).any { it.canRead() }

        private fun builtIn(): Boolean = runCatching { Class.forName("$HOME.HealthTrackingService", false, Kit::class.java.classLoader) }.isSuccess

        /** Null when the kit is not on this watch. */
        fun open(context: Context): Kit? {
            if (builtIn()) return Kit(Kit::class.java.classLoader!!)
            val source = places(context).firstOrNull { it.canRead() } ?: return null
            // Android only runs code from a file that nobody can change, so the kit is copied into the app first.
            val own = File(context.codeCacheDir, "kit-${source.length()}-${source.lastModified()}.jar")
            if (!own.exists()) {
                context.codeCacheDir.listFiles { f -> f.name.startsWith("kit-") }?.forEach { it.delete() }
                val part = File(context.codeCacheDir, "kit-part")
                source.copyTo(part, overwrite = true)
                check(part.renameTo(own) && own.setReadOnly()) { "the kit could not be copied" }
            }
            return Kit(DexClassLoader(own.path, null, null, Kit::class.java.classLoader))
        }

        private fun Any.call(name: String): Any? = javaClass.getMethod(name).open().let { invoking { it.invoke(this) } }

        /** The kit may hand out objects of classes it doesn't show. */
        private fun Method.open(): Method = apply { isAccessible = true }

        /** Throws what the kit threw, without reflection's wrapping. */
        private inline fun <T> invoking(work: () -> T): T = try {
            work()
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }

        /** Every object has these three; a listener made by hand has to answer them too. */
        private fun answer(heard: (Method, Array<Any?>) -> Unit) = InvocationHandler { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args[0]
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Aniki"
                else -> {
                    heard(method, args ?: emptyArray())
                    null
                }
            }
        }
    }
}
