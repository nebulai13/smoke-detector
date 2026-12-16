package org.smokedetector.screens

import org.smokedetector.core.session.CoreLogger

/**
 * Where the screen models report what they caught and did not expect (the `CoroutineExceptionHandler` of each model):
 * the class name of the exception only, never its message (it might quote anything) and never data. The app sets
 * [logger] once at its start (the same `CoreLogger` the core gets); the default writes nothing, as in the tests.
 *
 * One object for the process rather than a parameter of every model: the models' constructors are public and the tests
 * make them without a logger.
 */
public object ScreensLog {
    @Volatile
    public var logger: CoreLogger = CoreLogger.NONE

    /** "[where] caught an unexpected IllegalStateException." */
    internal fun caught(where: String, error: Throwable) {
        try {
            logger.log("$where caught an unexpected ${error.javaClass.simpleName}.")
        } catch (_: Exception) {
            // A logger that fails must not turn a handled failure into an unhandled one.
        }
    }
}
