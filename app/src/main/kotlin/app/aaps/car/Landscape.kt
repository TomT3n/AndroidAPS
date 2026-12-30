package app.aaps.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt

/**
 * The sky and the mountains of the home page (`himmel.html`), for the pictures that are not a page: the car and the widget.
 * The shapes are the same as there. The dark look always: a car is dark at night too.
 *
 * The car has stronger colours of its own. Android Auto lays a film in the main colour of the picture over it, and the calm
 * colours of the page became grey behind that.
 */
enum class Landscape(private val sky: List<String>, private val hills: List<Pair<String, String>>, private val ridges: List<Ridge>) {

    TARGET(
        listOf("#1B3048", "#2F4A68", "#5A5F84"),
        listOf("#5B6080" to "#57526F", "#474864" to "#443F56", "#3B3C56" to "#2F3246", "#222938" to "#1D2331"), Ridges.ALL[0]
    ),
    HIGH(
        listOf("#24374F", "#4A4C6D", "#80687A"),
        listOf("#806776" to "#745B6C", "#5E4C60" to "#544459", "#473D50" to "#343144", "#242736" to "#1D2331"), Ridges.ALL[1]
    ),
    LOW(
        listOf("#33192F", "#5C2036", "#93303B"),
        listOf("#83303F" to "#74293A", "#642436" to "#562033", "#4C1F30" to "#38202E", "#251F2C" to "#1D2331"), Ridges.ALL[2]
    ),

    /** No reading that counts. */
    NONE(
        listOf("#1E2733", "#2B3543", "#414B5A"),
        listOf("#414A58" to "#3C4452", "#363E4B" to "#323946", "#2D3441" to "#28303C", "#212835" to "#1D2331"), Ridges.ALL[0]
    ),
    CAR_TARGET(listOf("#0E4C8C", "#2E86C9", "#8FC3E6"), plain("#5E93C4", "#36699F", "#1E4674", "#102B4C"), Ridges.ALL[0]),
    CAR_HIGH(listOf("#9A5508", "#D98C1E", "#FFD27F"), plain("#DB9A45", "#B8752C", "#875322", "#4A2E18"), Ridges.ALL[1]),
    CAR_LOW(listOf("#7A1026", "#C4283C", "#F0685F"), plain("#B53642", "#8A2234", "#6B1A2C", "#3E1220"), Ridges.ALL[2]);

    /** The hills stand between [from] and [to], as shares of the height of the picture. */
    fun drawOn(canvas: Canvas, bitmap: Bitmap, from: Float = 0f, to: Float = 1f) {
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, height, sky.map { it.toColorInt() }.toIntArray(), floatArrayOf(0f, .38f, .62f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width, height, paint)
        ridges.forEach { ridge ->
            val scale = height * (to - from) / HEIGHT
            val above = height * from
            val heights = ridge.heights
            val path = Path().apply {
                moveTo(0f, height)
                heights.forEachIndexed { index, y -> lineTo(width * index / (heights.size - 1), above + y * scale) }
                lineTo(width, height)
                close()
            }
            paint.shader = LinearGradient(0f, above + ridge.top * scale, 0f, above + (ridge.top + FADE) * scale, colour(ridge.place) { it.first }, colour(ridge.place) { it.second }, Shader.TileMode.CLAMP)
            canvas.drawPath(path, paint)
        }
    }

    /** The colour at [place], from 1 (the farthest hill) to 4 (the ground). */
    private fun colour(place: Float, end: (Pair<String, String>) -> String): Int {
        val before = place.toInt().coerceAtMost(hills.size - 1)
        return ColorUtils.blendARGB(end(hills[before - 1]).toColorInt(), end(hills[before]).toColorInt(), place - before)
    }

    private companion object {

        const val HEIGHT = 732f
        const val FADE = 150f
    }
}

private fun plain(vararg colours: String): List<Pair<String, String>> = colours.map { it to it }

/** One line of hills: its place in the depth, where its light begins, and its height from the left to the right. */
class Ridge(val place: Float, val top: Float, line: String) {

    val heights: List<Float> = line.split(' ').map { it.toFloat() }
}

private object Ridges {

    /** Made from the same shapes as the page. */
    val ALL: List<List<Ridge>> = listOf(
        listOf(
            Ridge(1f, 180f, "230 229 225 226 228 228 230 229 232 237 238 238 235 232 234 235 237 238 236 240 242 242 240 232 227 224 220 219 215 213 216 217 221 219 216 216 215 219 221 220 224 227 232 236 233 231 227 224 224 219 217 215 215 220 220 218 216 212 212 211 208"),
            Ridge(2f, 268f, "276 274 271 269 267 261 260 261 264 270 272 273 275 275 278 276 273 272 271 276 279 280 283 284 287 291 291 292 294 298 306 312 318 322 325 331 332 331 328 324 324 324 323 323 320 320 321 319 317 312 309 310 311 315 316 316 320 321 323 321 315"),
            Ridge(3f, 360f, "388 390 393 393 391 388 384 382 380 376 374 371 370 372 371 369 367 366 367 367 367 368 369 373 376 377 378 376 375 376 375 375 374 375 379 382 387 389 390 394 397 401 404 406 410 414 419 423 422 422 421 420 419 415 412 411 410 412 411 410 409"),
            Ridge(4f, 444f, "498 497 496 495 494 494 493 492 490 489 489 488 487 485 484 485 486 486 487 486 487 487 486 484 482 480 479 478 478 477 476 477 477 478 478 477 478 479 481 483 483 485 486 487 487 484 482 480 478 477 474 472 471 469 468 467 465 463 461 461 461")
        ),
        listOf(
            Ridge(1f, 176f, "228 228 226 227 228 226 225 224 224 225 224 223 223 224 228 230 232 233 233 236 236 235 234 231 232 233 234 235 233 233 233 232 230 227 224 224 223 224 223 222 222 221 219 216 210 206 204 203 203 203 204 207 209 213 213 213 213 213 216 218 218"),
            Ridge(1.6f, 224f, "262 262 261 262 260 259 260 261 263 263 261 259 256 254 251 245 242 239 240 242 242 244 246 249 252 253 254 256 258 262 265 268 270 271 274 275 274 274 273 273 276 277 278 278 279 281 282 282 281 281 283 285 287 290 290 292 293 294 294 291 289"),
            Ridge(2.3f, 276f, "336 336 336 337 337 337 338 340 343 346 346 346 345 345 344 342 340 338 338 339 338 337 335 333 333 331 329 328 326 326 327 327 326 323 322 320 317 314 309 305 304 302 301 299 296 295 292 290 288 284 283 282 283 284 284 284 286 287 289 289 290"),
            Ridge(3.1f, 358f, "407 407 408 405 402 400 397 395 392 389 387 386 387 387 387 387 386 387 389 389 391 392 395 399 402 404 404 404 406 406 405 405 404 405 406 407 407 406 406 406 406 406 405 406 408 409 411 411 410 410 408 407 404 401 399 398 397 396 394 393 392"),
            Ridge(4f, 446f, "478 478 479 479 479 480 479 480 481 483 485 486 488 491 493 495 496 496 497 497 498 498 497 496 496 495 494 492 490 489 488 487 486 485 485 484 485 484 483 482 480 479 478 477 476 475 475 475 474 474 473 473 474 474 475 476 478 480 483 484 485")
        ),
        listOf(
            Ridge(1f, 186f, "232 233 231 229 227 225 224 220 218 217 216 218 217 215 214 211 210 208 204 202 200 201 203 203 204 204 206 210 212 214 216 218 224 228 231 234 234 237 239 239 240 238 240 243 244 247 246 245 246 245 243 240 236 234 233 233 233 231 231 232 234"),
            Ridge(2.2f, 261f, "305 302 304 307 310 314 315 318 321 321 322 321 322 324 326 328 328 326 327 325 323 320 315 313 312 311 311 308 307 305 303 302 298 294 292 289 289 288 285 283 281 281 280 278 277 277 279 283 285 289 291 294 298 299 299 299 299 302 303 304 306"),
            Ridge(3.4f, 382f, "433 432 432 432 429 428 427 426 425 423 420 417 413 411 408 404 402 401 401 402 402 401 401 401 402 401 400 399 399 400 401 400 400 399 399 399 398 398 397 399 402 405 408 410 412 415 417 418 419 419 421 423 425 426 426 428 429 430 430 429 430")
        )
    )
}
