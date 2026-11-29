package com.ssmath.app

internal class CollectionValidationException(
    val argument: String,
    val expected: String,
    cause: IllegalArgumentException
) : IllegalArgumentException("$argument must be $expected.", cause)

// Only application-authored labels/constraints belong here, never raw input or unknown setting keys.
internal inline fun <T> collectionValidation(argument: String, expected: String, action: () -> T): T =
    try {
        action()
    } catch (error: CollectionValidationException) {
        throw error
    } catch (error: IllegalArgumentException) {
        throw CollectionValidationException(argument, expected, error)
    }
