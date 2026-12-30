package com.example.calmbuds.ui.components

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.example.calmbuds.model.DeviceIconType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin real-time volumetric 3D mesh renderer for Bluetooth headsets.
 * Features genuine 3D solid geometry (depth, curved surfaces, hinged lid, earbuds/earcups),
 * perspective projection, backface culling, painter's depth sort, and 3-light Blinn-Phong studio
 * shading — shared cleanly by both the desktop overlay popup and the Compose in-app popup!
 */
class Headset3DRenderer(
    val type: DeviceIconType,
    private val darkSurface: Boolean
) {
    private data class Vec3(val x: Float, val y: Float, val z: Float)

    private data class Tri(
        val a: Vec3,
        val b: Vec3,
        val c: Vec3,
        val baseR: Int,
        val baseG: Int,
        val baseB: Int,
        val shininess: Float = 24f,
        val specularStrength: Float = 0.42f,
        val doubleSided: Boolean = false
    )

    private class ProjectedTri(
        var x1: Float = 0f,
        var y1: Float = 0f,
        var x2: Float = 0f,
        var y2: Float = 0f,
        var x3: Float = 0f,
        var y3: Float = 0f,
        var depth: Float = 0f,
        var color: Int = 0
    )

    private val triangles: List<Tri> = buildMesh(type)
    private val projectedPool: Array<ProjectedTri> = Array(triangles.size) { ProjectedTri() }
    private val visibleList: ArrayList<ProjectedTri> = ArrayList(triangles.size)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.65f
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val triPath = Path()
    private val orbitRect = RectF()

    // Normalized studio lighting vectors (key light top-left-front, cool rim right-back)
    private val keyLight = normalize(Vec3(-0.46f, -0.68f, -0.57f))
    private val rimLight = normalize(Vec3(0.66f, -0.25f, 0.70f))
    private val viewDir = Vec3(0f, 0f, -1f)
    private val halfVec = normalize(Vec3(keyLight.x + viewDir.x, keyLight.y + viewDir.y, keyLight.z + viewDir.z))
    private var lastShadowW = -1f
    private var lastShadowH = -1f

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        yawDeg: Float,
        pitchDeg: Float = 14f,
        bobOffsetPx: Float = 0f
    ) {
        if (width <= 1f || height <= 1f) return
        val cx = width * 0.5f
        val cy = height * 0.48f + bobOffsetPx
        val scale = minOf(width, height) * 0.37f

        // 1. Soft 3D perspective studio pedestal shadow & subtle orbit ring (shader cached per size)
        val shadowCy = height * 0.86f
        val shadowRx = minOf(width, height) * 0.31f
        val shadowRy = shadowRx * 0.24f
        if (lastShadowW != width || lastShadowH != height || shadowPaint.shader == null) {
            lastShadowW = width
            lastShadowH = height
            shadowPaint.shader = RadialGradient(
                cx,
                shadowCy,
                shadowRx.coerceAtLeast(1f),
                intArrayOf(
                    Color.argb(if (darkSurface) 130 else 66, 0, 12, 30),
                    Color.argb(0, 0, 12, 30)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.save()
        canvas.scale(1f, shadowRy / shadowRx.coerceAtLeast(1f), cx, shadowCy)
        canvas.drawCircle(cx, shadowCy, shadowRx, shadowPaint)
        canvas.restore()

        orbitPaint.strokeWidth = max(1.2f, minOf(width, height) * 0.011f)
        orbitPaint.color = if (darkSurface) Color.argb(65, 90, 170, 255) else Color.argb(55, 0, 122, 255)
        orbitRect.set(cx - shadowRx * 1.08f, shadowCy - shadowRy * 1.08f, cx + shadowRx * 1.08f, shadowCy + shadowRy * 1.08f)
        canvas.drawOval(orbitRect, orbitPaint)

        // 2. Transform, cull, light & depth-sort all 3D mesh triangles (allocation-free hot loop)
        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
        val cyaw = cos(yawRad)
        val syaw = sin(yawRad)
        val cpitch = cos(pitchRad)
        val spitch = sin(pitchRad)
        val camDist = 4.2f

        visibleList.clear()
        var poolIdx = 0

        for (tri in triangles) {
            val ax = tri.a.x; val ay = tri.a.y; val az = tri.a.z
            val a1x = ax * cyaw + az * syaw
            val a1z = -ax * syaw + az * cyaw
            val tay = ay * cpitch - a1z * spitch
            val taz = ay * spitch + a1z * cpitch

            val bx = tri.b.x; val by = tri.b.y; val bz = tri.b.z
            val b1x = bx * cyaw + bz * syaw
            val b1z = -bx * syaw + bz * cyaw
            val tby = by * cpitch - b1z * spitch
            val tbz = by * spitch + b1z * cpitch

            val cx3 = tri.c.x; val cy3 = tri.c.y; val cz3 = tri.c.z
            val c1x = cx3 * cyaw + cz3 * syaw
            val c1z = -cx3 * syaw + cz3 * cyaw
            val tcy = cy3 * cpitch - c1z * spitch
            val tcz = cy3 * spitch + c1z * cpitch

            // Face normal via cross product
            val ux = b1x - a1x
            val uy = tby - tay
            val uz = tbz - taz
            val vx = c1x - a1x
            val vy = tcy - tay
            val vz = tcz - taz
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            if (nLen < 1e-6f) continue
            nx /= nLen
            ny /= nLen
            nz /= nLen

            // Camera looks from (0, 0, -camDist) toward +Z, so front-facing normals have nz < 0
            val centX = (a1x + b1x + c1x) / 3f
            val centY = (tay + tby + tcy) / 3f
            val centZ = (taz + tbz + tcz) / 3f
            val toCamX = -centX
            val toCamY = -centY
            val toCamZ = -camDist - centZ
            val facing = nx * toCamX + ny * toCamY + nz * toCamZ
            if (facing <= 0f) {
                if (!tri.doubleSided) continue
                nx = -nx
                ny = -ny
                nz = -nz
            }

            // Blinn-Phong studio lighting (precomputed halfVec)
            val keyDot = max(0f, nx * keyLight.x + ny * keyLight.y + nz * keyLight.z)
            val rimDot = max(0f, nx * rimLight.x + ny * rimLight.y + nz * rimLight.z)
            val specDot = max(0f, nx * halfVec.x + ny * halfVec.y + nz * halfVec.z)
            val spec = specDot.pow(tri.shininess) * tri.specularStrength

            val hemiAmbient = 0.34f + 0.14f * (-ny).coerceIn(-1f, 1f)
            val diffuse = hemiAmbient + keyDot * 0.62f + rimDot * 0.18f

            val rimBlueBoost = rimDot * 22f
            val specWhite = spec * 255f
            val r = (tri.baseR * diffuse + specWhite).toInt().coerceIn(0, 255)
            val g = (tri.baseG * diffuse + specWhite + rimBlueBoost * 0.45f).toInt().coerceIn(0, 255)
            val b = (tri.baseB * diffuse + specWhite + rimBlueBoost).toInt().coerceIn(0, 255)

            // Perspective projection
            val fA = camDist / (camDist + taz).coerceAtLeast(0.8f)
            val fB = camDist / (camDist + tbz).coerceAtLeast(0.8f)
            val fC = camDist / (camDist + tcz).coerceAtLeast(0.8f)

            val slot = projectedPool[poolIdx++]
            slot.x1 = cx + a1x * scale * fA
            slot.y1 = cy + tay * scale * fA
            slot.x2 = cx + b1x * scale * fB
            slot.y2 = cy + tby * scale * fB
            slot.x3 = cx + c1x * scale * fC
            slot.y3 = cy + tcy * scale * fC
            slot.depth = centZ
            slot.color = Color.rgb(r, g, b)
            visibleList.add(slot)
        }

        // Painter's sort: farthest (+Z) first, nearest (-Z) last
        visibleList.sortByDescending { it.depth }

        for (i in 0 until visibleList.size) {
            val pt = visibleList[i]
            triPath.rewind()
            triPath.moveTo(pt.x1, pt.y1)
            triPath.lineTo(pt.x2, pt.y2)
            triPath.lineTo(pt.x3, pt.y3)
            triPath.close()
            fillPaint.color = pt.color
            edgePaint.color = pt.color
            canvas.drawPath(triPath, fillPaint)
            // Hairline same-color stroke eliminates sub-pixel polygon seams
            canvas.drawPath(triPath, edgePaint)
        }
    }

    private fun normalize(v: Vec3): Vec3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(1e-6f)
        return Vec3(v.x / len, v.y / len, v.z / len)
    }

    private fun buildMesh(type: DeviceIconType): List<Tri> {
        val out = ArrayList<Tri>(640)
        when (type) {
            DeviceIconType.TWS_CASE -> buildAirPodsCaseMesh(out)
            DeviceIconType.OVER_EAR -> buildOverEarHeadphonesMesh(out)
            DeviceIconType.EARBUDS -> buildEarbudsPairMesh(out)
            DeviceIconType.GENERIC -> buildGenericHeadsetMesh(out)
            DeviceIconType.SPEAKER -> buildSpeakerMesh(out)
        }
        return out
    }

    /**
     * Sculpted 3D Open Charging Case + Two Volumetric AirPods-style Earbuds.
     */
    private fun buildAirPodsCaseMesh(out: MutableList<Tri>) {
        // Glossy ceramic pearl-white case body (rounded capsule extruded in 3D with full depth)
        addRoundedBox(
            out,
            cx = 0f, cy = 0.28f, cz = 0f,
            rx = 0.72f, ry = 0.44f, rz = 0.36f,
            r = 242, g = 244, b = 248,
            shininess = 36f, spec = 0.55f
        )
        // Dark interior acoustic cradle top cavity
        addRoundedBox(
            out,
            cx = 0f, cy = -0.10f, cz = 0f,
            rx = 0.58f, ry = 0.08f, rz = 0.24f,
            r = 195, g = 200, b = 210,
            shininess = 14f, spec = 0.22f
        )
        // Rear metallic brushed aluminum hinge
        addRoundedBox(
            out,
            cx = 0f, cy = -0.10f, cz = 0.35f,
            rx = 0.28f, ry = 0.07f, rz = 0.06f,
            r = 178, g = 186, b = 198,
            shininess = 50f, spec = 0.72f
        )
        // Front glowing green status LED dot
        addSphere(
            out,
            cx = 0f, cy = 0.20f, cz = -0.365f,
            rx = 0.045f, ry = 0.045f, rz = 0.025f,
            r = 46, g = 218, b = 115,
            rings = 5, segs = 8,
            shininess = 40f, spec = 0.6f
        )

        // Hinged 3D open top lid (tilted cleanly back behind the earbuds)
        addTiltedRoundedBox(
            out,
            pivotY = -0.12f, pivotZ = 0.33f,
            localCx = 0f, localCy = -0.38f, localCz = -0.18f,
            rx = 0.71f, ry = 0.32f, rz = 0.24f,
            tiltXDeg = -22f,
            r = 244, g = 246, b = 250,
            shininess = 36f, spec = 0.55f
        )

        // Left & Right 3D Earbuds standing upright inside the open case!
        for (side in floatArrayOf(-1f, 1f)) {
            val ex = side * 0.27f
            // Sculpted oval earbud head
            addSphere(
                out,
                cx = ex, cy = -0.30f, cz = -0.02f,
                rx = 0.19f, ry = 0.16f, rz = 0.17f,
                r = 248, g = 250, b = 253,
                rings = 8, segs = 12,
                shininess = 42f, spec = 0.62f
            )
            // Dark acoustic vent grille on earbud face
            addSphere(
                out,
                cx = ex + side * 0.07f, cy = -0.30f, cz = -0.15f,
                rx = 0.055f, ry = 0.075f, rz = 0.04f,
                r = 38, g = 42, b = 50,
                rings = 5, segs = 8,
                shininess = 18f, spec = 0.25f
            )
            // Cylindrical 3D earbud stem
            addCylinder(
                out,
                cx = ex - side * 0.04f, yTop = -0.22f, yBot = 0.08f, cz = 0.0f,
                radiusTop = 0.058f, radiusBot = 0.048f,
                r = 240, g = 243, b = 248,
                segs = 10, shininess = 36f, spec = 0.55f
            )
        }
    }

    /**
     * Sculpted 3D Over-Ear Headphones (AirPods Max style): volumetric tubular arch, metallic arms,
     * thick anodized 3D earcups + dark plush inner ear cushions.
     */
    private fun buildOverEarHeadphonesMesh(out: MutableList<Tri>) {
        // Volumetric 3D tubular headband arch
        val archSegs = 16
        val tubeSegs = 8
        val archRx = 0.70f
        val archRy = 0.62f
        val archCy = 0.02f
        val tubeR = 0.095f
        val tubeDepthScale = 1.55f

        val rings = Array(archSegs + 1) { i ->
            val theta = PI.toFloat() + (i.toFloat() / archSegs) * PI.toFloat() // 180° -> 360°
            val cx = cos(theta) * archRx
            val cy = archCy + sin(theta) * archRy
            // Radial outward vector in XY plane
            val ox = cos(theta)
            val oy = sin(theta)
            Array(tubeSegs) { j ->
                val phi = (j.toFloat() / tubeSegs) * (2f * PI.toFloat())
                val radial = cos(phi) * tubeR
                val z = sin(phi) * tubeR * tubeDepthScale
                Vec3(cx + ox * radial, cy + oy * radial, z)
            }
        }
        val bandR = if (darkSurface) 170 else 198
        val bandG = if (darkSurface) 198 else 212
        val bandB = if (darkSurface) 235 else 232
        for (i in 0 until archSegs) {
            for (j in 0 until tubeSegs) {
                val jNext = (j + 1) % tubeSegs
                val p00 = rings[i][j]
                val p10 = rings[i + 1][j]
                val p11 = rings[i + 1][jNext]
                val p01 = rings[i][jNext]
                out.add(Tri(p00, p10, p11, bandR, bandG, bandB, shininess = 34f, specularStrength = 0.48f))
                out.add(Tri(p00, p11, p01, bandR, bandG, bandB, shininess = 34f, specularStrength = 0.48f))
            }
        }

        // Left & Right metallic telescoping stems + thick sculpted 3D earcups + ear cushions
        for (side in floatArrayOf(-1f, 1f)) {
            val stemX = side * 0.69f
            addCylinder(
                out,
                cx = stemX, yTop = -0.02f, yBot = 0.24f, cz = 0f,
                radiusTop = 0.045f, radiusBot = 0.042f,
                r = 212, g = 218, b = 228,
                segs = 8, shininess = 56f, spec = 0.72f
            )
            // Outer anodized metallic earcup shell
            addSphere(
                out,
                cx = side * 0.64f, cy = 0.36f, cz = 0f,
                rx = 0.22f, ry = 0.36f, rz = 0.29f,
                r = if (darkSurface) 195 else 224,
                g = if (darkSurface) 206 else 230,
                b = if (darkSurface) 222 else 240,
                rings = 9, segs = 14,
                shininess = 48f, spec = 0.65f
            )
            // Inner dark acoustic memory-foam cushion facing inward
            addSphere(
                out,
                cx = side * 0.50f, cy = 0.36f, cz = 0f,
                rx = 0.11f, ry = 0.32f, rz = 0.25f,
                r = 56, g = 62, b = 74,
                rings = 7, segs = 12,
                shininess = 10f, spec = 0.14f
            )
            // Subtle accent metallic ring on outer cup center
            addSphere(
                out,
                cx = side * 0.84f, cy = 0.36f, cz = 0f,
                rx = 0.04f, ry = 0.14f, rz = 0.12f,
                r = 52, g = 142, b = 250,
                rings = 5, segs = 10,
                shininess = 44f, spec = 0.65f
            )
        }
    }

    /**
     * Pair of volumetric floating 3D In-Ear Earbuds.
     */
    private fun buildEarbudsPairMesh(out: MutableList<Tri>) {
        for (side in floatArrayOf(-1f, 1f)) {
            val ex = side * 0.42f
            // Sculpted glossy earbud chamber
            addSphere(
                out,
                cx = ex, cy = -0.18f, cz = 0f,
                rx = 0.28f, ry = 0.24f, rz = 0.25f,
                r = 244, g = 246, b = 251,
                rings = 9, segs = 14,
                shininess = 44f, spec = 0.62f
            )
            // Silicone ear tip angled slightly inward
            addSphere(
                out,
                cx = ex - side * 0.22f, cy = -0.14f, cz = -0.06f,
                rx = 0.13f, ry = 0.15f, rz = 0.14f,
                r = 216, g = 222, b = 232,
                rings = 6, segs = 10,
                shininess = 18f, spec = 0.25f
            )
            // Acoustic black mesh sensor
            addSphere(
                out,
                cx = ex + side * 0.08f, cy = -0.18f, cz = -0.22f,
                rx = 0.07f, ry = 0.10f, rz = 0.05f,
                r = 40, g = 45, b = 55,
                rings = 5, segs = 8,
                shininess = 16f, spec = 0.22f
            )
            // Tapered glossy stem
            addCylinder(
                out,
                cx = ex + side * 0.05f, yTop = -0.06f, yBot = 0.56f, cz = 0.02f,
                radiusTop = 0.088f, radiusBot = 0.065f,
                r = 238, g = 241, b = 247,
                segs = 12, shininess = 42f, spec = 0.58f
            )
            // Metallic silver charging cap at stem bottom
            addCylinder(
                out,
                cx = ex + side * 0.05f, yTop = 0.54f, yBot = 0.62f, cz = 0.02f,
                radiusTop = 0.066f, radiusBot = 0.054f,
                r = 165, g = 178, b = 196,
                segs = 10, shininess = 60f, spec = 0.78f
            )
        }
    }

    /**
     * Sculpted 3D Neckband / Generic Bluetooth Headset: ergonomic curved metallic collar,
     * dual control capsules with ice-blue LED accents, and two angled magnetic earbuds.
     */
    private fun buildGenericHeadsetMesh(out: MutableList<Tri>) {
        val arcSegs = 18
        val tubeSegs = 8
        val rx = 0.62f
        val rz = 0.44f
        val tubeR = 0.068f
        val collarR = if (darkSurface) 72 else 86
        val collarG = if (darkSurface) 78 else 94
        val collarB = if (darkSurface) 94 else 112

        val rings = Array(arcSegs + 1) { i ->
            // Open U-collar opening toward front (-Z)
            val theta = (-0.28f + (i.toFloat() / archSpan(arcSegs)) * 1.56f) * PI.toFloat()
            val cx = cos(theta) * rx
            val cz = sin(theta) * rz
            val cy = 0.16f - sin(theta) * 0.18f
            val ox = cos(theta)
            val oz = sin(theta)
            Array(tubeSegs) { j ->
                val phi = (j.toFloat() / tubeSegs) * (2f * PI.toFloat())
                val radial = cos(phi) * tubeR
                val yOff = sin(phi) * tubeR * 1.15f
                Vec3(cx + ox * radial, cy + yOff, cz + oz * radial)
            }
        }
        for (i in 0 until arcSegs) {
            for (j in 0 until tubeSegs) {
                val jn = (j + 1) % tubeSegs
                val p00 = rings[i][j]
                val p10 = rings[i + 1][j]
                val p11 = rings[i + 1][jn]
                val p01 = rings[i][jn]
                out.add(Tri(p00, p10, p11, collarR, collarG, collarB, shininess = 32f, specularStrength = 0.48f))
                out.add(Tri(p00, p11, p01, collarR, collarG, collarB, shininess = 32f, specularStrength = 0.48f))
            }
        }

        // Dual front control capsules + glowing LED + angled magnetic earbuds
        for (side in floatArrayOf(-1f, 1f)) {
            val capX = side * 0.42f
            addRoundedBox(
                out,
                cx = capX, cy = 0.28f, cz = -0.34f,
                rx = 0.11f, ry = 0.085f, rz = 0.18f,
                r = 165, g = 178, b = 198,
                shininess = 48f, spec = 0.65f
            )
            addSphere(
                out,
                cx = capX + side * 0.03f, cy = 0.26f, cz = -0.525f,
                rx = 0.035f, ry = 0.035f, rz = 0.02f,
                r = 72, g = 195, b = 255,
                rings = 5, segs = 8,
                shininess = 46f, spec = 0.72f
            )
            // Short cable stem dropping down to angled magnetic earbud
            addCylinder(
                out,
                cx = capX * 0.78f, yTop = -0.18f, yBot = 0.24f, cz = -0.30f,
                radiusTop = 0.028f, radiusBot = 0.026f,
                r = 120, g = 132, b = 152,
                segs = 8, shininess = 28f, spec = 0.40f
            )
            // Sculpted earbud pod
            addSphere(
                out,
                cx = capX * 0.66f, cy = -0.24f, cz = -0.28f,
                rx = 0.16f, ry = 0.14f, rz = 0.15f,
                r = if (darkSurface) 225 else 242,
                g = if (darkSurface) 232 else 246,
                b = if (darkSurface) 244 else 252,
                rings = 7, segs = 12,
                shininess = 44f, spec = 0.62f
            )
            // Dark silicone ear tip
            addSphere(
                out,
                cx = capX * 0.44f, cy = -0.26f, cz = -0.34f,
                rx = 0.08f, ry = 0.09f, rz = 0.09f,
                r = 46, g = 52, b = 64,
                rings = 5, segs = 8,
                shininess = 14f, spec = 0.18f
            )
        }
    }

    private fun archSpan(segs: Int): Float = segs.toFloat().coerceAtLeast(1f)

    /**
     * Sculpted 3D Hi-Fi / HomePod-style Smart Bluetooth Speaker:
     * beveled acoustic fabric barrel, glowing cyan-violet top touch ring, front woofer & tweeter
     * drivers with brushed metallic surrounds, and sleek aluminum pedestal base.
     */
    private fun buildSpeakerMesh(out: MutableList<Tri>) {
        val bodyR = if (darkSurface) 62 else 74
        val bodyG = if (darkSurface) 68 else 82
        val bodyB = if (darkSurface) 82 else 98

        // Beveled rounded acoustic mesh barrel
        addRoundedBox(
            out,
            cx = 0f, cy = 0.02f, cz = 0f,
            rx = 0.56f, ry = 0.60f, rz = 0.50f,
            r = bodyR, g = bodyG, b = bodyB,
            shininess = 18f, spec = 0.28f
        )
        // Brushed aluminum pedestal foot
        addCylinder(
            out,
            cx = 0f, yTop = 0.58f, yBot = 0.66f, cz = 0f,
            radiusTop = 0.40f, radiusBot = 0.46f,
            r = 165, g = 174, b = 188,
            segs = 16, shininess = 56f, spec = 0.72f
        )
        // Glossy top control deck
        addSphere(
            out,
            cx = 0f, cy = -0.57f, cz = 0f,
            rx = 0.44f, ry = 0.07f, rz = 0.40f,
            r = 36, g = 40, b = 50,
            rings = 5, segs = 14,
            shininess = 52f, spec = 0.70f
        )
        // Glowing cyan-violet touch halo recessed on top
        addSphere(
            out,
            cx = 0f, cy = -0.605f, cz = 0f,
            rx = 0.26f, ry = 0.038f, rz = 0.23f,
            r = 68, g = 198, b = 255,
            rings = 5, segs = 14,
            shininess = 60f, spec = 0.80f
        )
        addSphere(
            out,
            cx = 0f, cy = -0.618f, cz = 0f,
            rx = 0.14f, ry = 0.026f, rz = 0.12f,
            r = 160, g = 128, b = 255,
            rings = 4, segs = 12,
            shininess = 60f, spec = 0.80f
        )

        // Front metallic woofer surround ring + deep recessed acoustic cone
        addSphere(
            out,
            cx = 0f, cy = 0.18f, cz = -0.47f,
            rx = 0.31f, ry = 0.31f, rz = 0.07f,
            r = 178, g = 188, b = 204,
            rings = 6, segs = 16,
            shininess = 58f, spec = 0.76f
        )
        addSphere(
            out,
            cx = 0f, cy = 0.18f, cz = -0.50f,
            rx = 0.23f, ry = 0.23f, rz = 0.06f,
            r = 32, g = 36, b = 46,
            rings = 6, segs = 14,
            shininess = 24f, spec = 0.34f
        )
        addSphere(
            out,
            cx = 0f, cy = 0.18f, cz = -0.525f,
            rx = 0.09f, ry = 0.09f, rz = 0.045f,
            r = 88, g = 142, b = 230,
            rings = 5, segs = 12,
            shininess = 52f, spec = 0.70f
        )

        // Upper front tweeter driver
        addSphere(
            out,
            cx = 0f, cy = -0.26f, cz = -0.47f,
            rx = 0.14f, ry = 0.14f, rz = 0.055f,
            r = 172, g = 182, b = 198,
            rings = 5, segs = 14,
            shininess = 56f, spec = 0.72f
        )
        addSphere(
            out,
            cx = 0f, cy = -0.26f, cz = -0.495f,
            rx = 0.085f, ry = 0.085f, rz = 0.04f,
            r = 34, g = 38, b = 48,
            rings = 5, segs = 10,
            shininess = 22f, spec = 0.30f
        )
    }

    private fun addSphere(
        out: MutableList<Tri>,
        cx: Float,
        cy: Float,
        cz: Float,
        rx: Float,
        ry: Float,
        rz: Float,
        r: Int,
        g: Int,
        b: Int,
        rings: Int,
        segs: Int,
        shininess: Float,
        spec: Float
    ) {
        val grid = Array(rings + 1) { i ->
            val v = i.toFloat() / rings
            val phi = v * PI.toFloat() // 0 (top) .. PI (bottom)
            val sp = sin(phi)
            val cp = cos(phi)
            Array(segs) { j ->
                val theta = (j.toFloat() / segs) * (2f * PI.toFloat())
                Vec3(
                    cx + rx * sp * cos(theta),
                    cy - ry * cp,
                    cz + rz * sp * sin(theta)
                )
            }
        }
        for (i in 0 until rings) {
            for (j in 0 until segs) {
                val jn = (j + 1) % segs
                val p00 = grid[i][j]
                val p10 = grid[i + 1][j]
                val p11 = grid[i + 1][jn]
                val p01 = grid[i][jn]
                if (i > 0) {
                    out.add(Tri(p00, p01, p11, r, g, b, shininess, spec))
                }
                if (i < rings - 1) {
                    out.add(Tri(p00, p11, p10, r, g, b, shininess, spec))
                }
            }
        }
    }

    private fun addRoundedBox(
        out: MutableList<Tri>,
        cx: Float,
        cy: Float,
        cz: Float,
        rx: Float,
        ry: Float,
        rz: Float,
        r: Int,
        g: Int,
        b: Int,
        shininess: Float,
        spec: Float
    ) {
        // Super-ellipsoid (p = 0.45) produces smooth Apple-like chamfered rounded boxes in 3D!
        val rings = 8
        val segs = 16
        fun sgnPow(v: Float, e: Float): Float {
            val av = kotlin.math.abs(v)
            val p = av.pow(e)
            return if (v < 0f) -p else p
        }
        val grid = Array(rings + 1) { i ->
            val phi = (i.toFloat() / rings) * PI.toFloat()
            val sp = sin(phi)
            val cp = cos(phi)
            Array(segs) { j ->
                val theta = (j.toFloat() / segs) * (2f * PI.toFloat())
                val x = sgnPow(sp * cos(theta), 0.50f)
                val y = sgnPow(-cp, 0.50f)
                val z = sgnPow(sp * sin(theta), 0.50f)
                Vec3(cx + rx * x, cy + ry * y, cz + rz * z)
            }
        }
        for (i in 0 until rings) {
            for (j in 0 until segs) {
                val jn = (j + 1) % segs
                val p00 = grid[i][j]
                val p10 = grid[i + 1][j]
                val p11 = grid[i + 1][jn]
                val p01 = grid[i][jn]
                if (i > 0) out.add(Tri(p00, p01, p11, r, g, b, shininess, spec))
                if (i < rings - 1) out.add(Tri(p00, p11, p10, r, g, b, shininess, spec))
            }
        }
    }

    private fun addTiltedRoundedBox(
        out: MutableList<Tri>,
        pivotY: Float,
        pivotZ: Float,
        localCx: Float,
        localCy: Float,
        localCz: Float,
        rx: Float,
        ry: Float,
        rz: Float,
        tiltXDeg: Float,
        r: Int,
        g: Int,
        b: Int,
        shininess: Float,
        spec: Float
    ) {
        val temp = ArrayList<Tri>(220)
        addRoundedBox(temp, localCx, localCy, localCz, rx, ry, rz, r, g, b, shininess, spec)
        val rad = Math.toRadians(tiltXDeg.toDouble()).toFloat()
        val ct = cos(rad)
        val st = sin(rad)
        fun rot(v: Vec3): Vec3 {
            val dy = v.y - pivotY
            val dz = v.z - pivotZ
            return Vec3(v.x, pivotY + dy * ct - dz * st, pivotZ + dy * st + dz * ct)
        }
        for (t in temp) {
            out.add(t.copy(a = rot(t.a), b = rot(t.b), c = rot(t.c)))
        }
    }

    private fun addCylinder(
        out: MutableList<Tri>,
        cx: Float,
        yTop: Float,
        yBot: Float,
        cz: Float,
        radiusTop: Float,
        radiusBot: Float,
        r: Int,
        g: Int,
        b: Int,
        segs: Int,
        shininess: Float,
        spec: Float
    ) {
        val topRing = Array(segs) { j ->
            val a = (j.toFloat() / segs) * (2f * PI.toFloat())
            Vec3(cx + radiusTop * cos(a), yTop, cz + radiusTop * sin(a))
        }
        val botRing = Array(segs) { j ->
            val a = (j.toFloat() / segs) * (2f * PI.toFloat())
            Vec3(cx + radiusBot * cos(a), yBot, cz + radiusBot * sin(a))
        }
        val topCenter = Vec3(cx, yTop, cz)
        val botCenter = Vec3(cx, yBot, cz)
        for (j in 0 until segs) {
            val jn = (j + 1) % segs
            out.add(Tri(topRing[j], topRing[jn], botRing[jn], r, g, b, shininess, spec))
            out.add(Tri(topRing[j], botRing[jn], botRing[j], r, g, b, shininess, spec))
            out.add(Tri(topCenter, topRing[jn], topRing[j], r, g, b, shininess, spec))
            out.add(Tri(botCenter, botRing[j], botRing[jn], r, g, b, shininess, spec))
        }
    }
}

/**
 * Reusable Compose 3D turntable showcasing any of the 5 Bluetooth audio device types
 * (盒装无线 / 头戴式 / 双耳塞 / 通用耳机 / 音响) with smooth volumetric Blinn-Phong lighting.
 */
@Composable
fun Device3DTurntable(
    type: DeviceIconType,
    darkSurface: Boolean,
    animateRotation: Boolean,
    extraYawDeg: Float = 0f,
    modifier: Modifier = Modifier
) {
    val renderer = remember(type, darkSurface) { Headset3DRenderer(type, darkSurface) }
    val yawDeg: Float
    val bobPx: Float

    if (animateRotation) {
        val spin = rememberInfiniteTransition(label = "device_3d_spin")
        val animYaw by spin.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 8200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "device_3d_yaw"
        )
        val animBob by spin.animateFloat(
            initialValue = -3.5f,
            targetValue = 3.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "device_3d_bob"
        )
        yawDeg = (animYaw + extraYawDeg) % 360f
        bobPx = animBob
    } else {
        yawDeg = (32f + extraYawDeg) % 360f
        bobPx = 0f
    }

    Canvas(modifier = modifier) {
        drawIntoCanvas { canvas ->
            renderer.draw(
                canvas = canvas.nativeCanvas,
                width = size.width,
                height = size.height,
                yawDeg = yawDeg,
                pitchDeg = 14f,
                bobOffsetPx = bobPx
            )
        }
    }
}
