package app.poruch.android

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.PoruchColors
import app.poruch.android.ui.categories
import app.poruch.android.ui.categoryIcon
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.MapPaint
import app.poruch.android.ui.Paper
import app.poruch.domain.District
import app.poruch.domain.EventCategory
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.MapPins
import app.poruch.domain.VenuePin
import app.poruch.domain.PoruchLog
import app.poruch.domain.shortId
import app.poruch.shared.MapEndpoints
import app.poruch.shared.MapTokens
import app.poruch.shared.poruchMapStyle
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Clock
import app.poruch.android.ui.clockAt

data class MapBounds(val south: Double, val west: Double, val north: Double, val east: Double)

private const val EventSource = "poruch-events"
private const val PointSource = "poruch-point"
private const val ClusterLayer = "poruch-cluster"
private const val PinLayer = "poruch-pin"
private const val PinCountLayer = "poruch-pin-count"
private const val PointLayer = "poruch-point-pin"
private const val ChosenPointIcon = "poruch-chosen"
private const val DistrictSource = "poruch-district"
private const val DistrictCasingLayer = "poruch-district-casing"
private const val DistrictLayer = "poruch-district-line"
private const val DistrictDotIcon = "poruch-district-dot"
private const val GlowLayer = "poruch-glow"
private const val BuildingsLayer = "poruch-buildings-3d"
private const val BeamSource = "poruch-beams"
private const val BeamLayer = "poruch-beams"
private const val SelectedPinIcon = "poruch-pin-selected"
private const val StackPrefix = "poruch-stack-"
/** Нахил «поруч» з превʼю: 58°, 900 мс; обʼєм видно лише між будинками, з zoom 14. */
private const val NearPitch = 58.0
private const val TiltMs = 900
private const val BuildingsZoom = 14.0
/** Порядок бітів у назві стосу кластера. */
private val StackCategories = EventCategory.selectable
/** Радіус кластера в dp, той самий, що на iOS: під ширину квитка-кластера (46 × до 1,3). */
private const val ClusterRadius = 60

class MapController {
    internal var apply: ((Double) -> Unit)? = null
    internal var tilt: (() -> Unit)? = null
    /** Камера нахилена: кнопка «3D» натиснута. */
    var pitched by mutableStateOf(false)
        internal set
    fun zoomIn() = apply?.invoke(1.0)
    fun zoomOut() = apply?.invoke(-1.0)
    fun toggle3D() = tilt?.invoke()
}

/** Обʼєм лише там, де він не гальмує: на слабкому телефоні мапа пласка. */
@Composable
fun rememberMapDepth(): Boolean {
    val context = LocalContext.current
    return remember { context.getSystemService(ActivityManager::class.java)?.isLowRamDevice != true }
}

object MapZoom {
    const val city = 12.0
    const val street = 15.0
}

/**
 * MapView вкладки на час життя кореня: створення MapView і розбір стилю — найдорожче на головному потоці. [styledDark] —
 * для якої теми зібрано стиль. Міні-мапи деталей і редактора створюють власні.
 */
class SharedMapView(private val context: Context) {
    private var created: MapView? = null
    val view: MapView
        get() = created ?: run { MapLibre.getInstance(context); MapView(context).apply { onCreate(Bundle()) } }.also { created = it }
    var styledDark: Boolean? = null
    fun destroy() { created?.apply { onPause(); onStop(); onDestroy() }; created = null }
}

val LocalSharedMapView = staticCompositionLocalOf<SharedMapView?> { null }

/** Мапа подій. Кластеризацію робить MapLibre всередині стилю, тож панорамування не перебудовує маркери. */
@Composable fun EventMap(
    events: List<EventIndexEntry>,
    latitude: Double,
    longitude: Double,
    modifier: Modifier = Modifier,
    selectedId: String? = null,
    chosenPoint: Pair<Double, Double>? = null,
    centerZoom: Double = MapZoom.city,
    controller: MapController? = null,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    centerToken: Int = 0,
    /** Інкремент завантажує стиль знову: повтор після збою. */
    retryToken: Int = 0,
    district: District? = null,
    interactive: Boolean = true,
    /** Стовпи світла над тим, що йде зараз: лише велика «Мапа», не мініатюри деталей, редактора й «Моїх місць». */
    beams: Boolean = false,
    onSelect: (String) -> Unit = {},
    onSelectStack: (List<String>) -> Unit = { ids -> ids.firstOrNull()?.let(onSelect) },
    onAreaChanged: (MapBounds) -> Unit = {},
    /** Центр камери, а не середина видимих меж: у Меркаторі це різні числа. */
    onCenterChanged: (Double, Double) -> Unit = { _, _ -> },
    /** Видимі межі після кожної зупинки камери, хоч від жесту, хоч від вибору; [onAreaChanged] — лише від жесту. */
    onViewportChanged: (MapBounds) -> Unit = {},
    onLoadFailed: (Boolean) -> Unit = {},
    shared: SharedMapView? = null,
    /** Мапу накрито (повна шторка): TalkBack її не бачить, інакше фокус ішов на невидиме. */
    hiddenFromAccessibility: Boolean = false,
    /** Метрів на dp у центрі камери, на кожен кадр руху. */
    onScaleChanged: ((Double) -> Unit)? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val colors = Poruch.colors
    val reducedMotion = Poruch.reducedMotion
    val depth = rememberMapDepth()
    val latestReduced by rememberUpdatedState(reducedMotion)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = shared?.view ?: remember { MapLibre.getInstance(context); MapView(context).apply { onCreate(Bundle()) } }
    SideEffect {
        view.importantForAccessibility =
            if (hiddenFromAccessibility) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleRevision by remember { mutableIntStateOf(0) }
    var gestured by remember { mutableStateOf(false) }
    val latestSelect by rememberUpdatedState(onSelect)
    val latestStack by rememberUpdatedState(onSelectStack)
    val latestArea by rememberUpdatedState(onAreaChanged)
    val latestCenter by rememberUpdatedState(onCenterChanged)
    val latestViewport by rememberUpdatedState(onViewportChanged)
    val latestFailure by rememberUpdatedState(onLoadFailed)
    val latestScale by rememberUpdatedState(onScaleChanged)

    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
        val failListener = MapView.OnDidFailLoadingMapListener { PoruchLog.w("map") { "style failed to load" }; latestFailure(true) }
        view.addOnDidFailLoadingMapListener(failListener)
        // Слухачі іменовані, щоб зняти їх при виході: спільна мапа інакше накопичувала б їх.
        val moveStarted = MapLibreMap.OnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) gestured = true
        }
        var ready: MapLibreMap? = null
        val idle = MapLibreMap.OnCameraIdleListener {
            val m = ready ?: return@OnCameraIdleListener
            m.cameraPosition.target?.let { latestCenter(it.latitude, it.longitude) }
            val bounds = m.projection.visibleRegion.latLngBounds.let {
                MapBounds(it.latitudeSouth, it.longitudeWest, it.latitudeNorth, it.longitudeEast)
            }
            latestViewport(bounds)
            if (!gestured) return@OnCameraIdleListener
            gestured = false
            latestArea(bounds)
        }
        val click = MapLibreMap.OnMapClickListener { point -> ready?.let { tap(it, point, latestStack) } ?: false }
        val scale = { m: MapLibreMap ->
            m.cameraPosition.target?.let { latestScale?.invoke(m.projection.getMetersPerPixelAtLatitude(it.latitude)) }
        }
        val move = MapLibreMap.OnCameraMoveListener { ready?.let(scale) }
        // Нахил міняє лише кнопка «3D»: кожен кадр руху без зміни нахилу виходить одразу.
        var lastPitched: Boolean? = null
        val pitch = MapLibreMap.OnCameraMoveListener {
            val m = ready ?: return@OnCameraMoveListener
            val pitched = m.cameraPosition.tilt > 1
            if (pitched != lastPitched) { lastPitched = pitched; syncPitch(m, controller) }
        }
        // Стоси кластерів малюємо, коли мапа вперше їх просить: жанрових поєднань забагато, щоб готувати всі.
        val missing = MapView.OnStyleImageMissingListener { id ->
            if (!id.startsWith(StackPrefix)) return@OnStyleImageMissingListener
            val present = StackCategories.filterIndexed { i, _ -> id.getOrNull(StackPrefix.length + i) == '1' }
            ready?.style?.addImage(id, stackBitmap(context, present, colors.canvas.toArgb(), colors.ink.toArgb(), density))
        }
        view.addOnStyleImageMissingListener(missing)
        // getMapAsync чекає на поверхню: на спільній мапі колбек може прийти вже після виходу й повісити слухачі, яких ніхто не зніме.
        var disposed = false
        view.getMapAsync { m ->
            if (disposed) return@getMapAsync
            ready = m
            map = m
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.setAllGesturesEnabled(interactive)
            m.cameraPosition = CameraPosition.Builder().target(LatLng(latitude, longitude)).zoom(centerZoom).build()
            m.addOnCameraMoveStartedListener(moveStarted)
            m.addOnCameraIdleListener(idle)
            if (controller != null) m.addOnCameraMoveListener(pitch)
            if (interactive) m.addOnMapClickListener(click)
            if (onScaleChanged != null) { m.addOnCameraMoveListener(move); scale(m) }
            controller?.apply = { delta ->
                val target = (m.cameraPosition.zoom + delta).coerceIn(m.minZoomLevel, m.maxZoomLevel)
                m.animateCamera(CameraUpdateFactory.zoomTo(target), 200)
            }
            controller?.tilt = { toggle3D(m, !latestReduced) }
        }
        onDispose {
            disposed = true
            controller?.apply = null
            controller?.tilt = null
            lifecycle.removeObserver(observer)
            view.removeOnDidFailLoadingMapListener(failListener)
            view.removeOnStyleImageMissingListener(missing)
            ready?.apply {
                removeOnCameraMoveStartedListener(moveStarted); removeOnCameraIdleListener(idle); removeOnMapClickListener(click)
                removeOnCameraMoveListener(move); removeOnCameraMoveListener(pitch)
            }
            view.onPause(); view.onStop()
            // Спільну мапу руйнує корінь.
            if (shared == null) view.onDestroy()
        }
    }

    // Новий стиль — нові джерела й шари: ревізія перезапускає ефекти, що їх наповнюють.
    LaunchedEffect(map, colors.dark, retryToken) {
        val ready = map ?: return@LaunchedEffect
        // Спільна мапа вже має стиль для цієї теми: лише повідомляємо ефекти нижче.
        if (shared != null) {
            val style = ready.style
            if (shared.styledDark == colors.dark && style?.getSource(EventSource) != null) {
                styleRevision++
                PoruchLog.d("map") { "style reused (${if (colors.dark) "dark" else "light"})" }
                return@LaunchedEffect
            }
            PoruchLog.d("map") { "shared map restyled: styledDark=${shared.styledDark} style=${style != null} source=${style?.getSource(EventSource) != null}" }
        }
        // Логотип рендерера прибираємо, атрибуцію даних (ліцензія тайлів) — лишаємо.
        ready.uiSettings.isLogoEnabled = false
        ready.uiSettings.setAttributionTintColor(colors.inkTertiary.toArgb())
        ready.setStyle(Style.Builder().fromJson(poruchMapStyle(colors.mapTokens(), tilesUrl(), glyphsUrl()))) { style ->
            registerImages(context, style, colors, density)
            // Пін — це місце, тож point_count рахував би місця; кількість подій збирає власна властивість. Прапорці жанрів
            // `f_<жанр>` складають назву картинки стосу.
            val clustering = GeoJsonOptions().withCluster(true).withClusterRadius(ClusterRadius).withClusterMaxZoom(15)
                .withClusterProperty("events", Expression.sum(Expression.accumulated(), Expression.get("events")), Expression.get("count"))
            StackCategories.forEach { category ->
                clustering.withClusterProperty(
                    "f_${category.key}", Expression.max(Expression.accumulated(), Expression.get("f_${category.key}")),
                    Expression.switchCase(
                        Expression.eq(Expression.get("category"), Expression.literal(category.key)), Expression.literal(1), Expression.literal(0)
                    )
                )
            }
            style.addSource(GeoJsonSource(EventSource, FeatureCollection.fromFeatures(emptyList()), clustering))
            style.addSource(GeoJsonSource(BeamSource, FeatureCollection.fromFeatures(emptyList())))
            style.addSource(GeoJsonSource(PointSource, FeatureCollection.fromFeatures(emptyList())))
            style.addSource(GeoJsonSource(DistrictSource, FeatureCollection.fromFeatures(emptyList())))
            // Межа під пінами: піни району лишаються над нею.
            style.addLayer(districtCasingLayer(colors))
            style.addLayer(districtLayer())
            style.addLayer(clusterLayer(colors))
            style.addLayer(pinLayer())
            style.addLayer(pinCountLayer(colors))
            style.addLayer(chosenPointLayer())
            // Будинки обʼємом лише в нахилі, під підписами вулиць; світло жанру лежить на землі під ними, стовпи — над.
            val buildings = buildingsLayer(colors.dark)
            if (style.getLayer("label-road-major") != null) style.addLayerBelow(buildings, "label-road-major")
            else style.addLayerBelow(buildings, DistrictCasingLayer)
            style.addLayerBelow(glowLayer(colors.dark), BuildingsLayer)
            style.addLayerAbove(beamLayer(), BuildingsLayer)
            syncPitch(ready, controller)
            latestFailure(false)
            shared?.styledDark = colors.dark
            styleRevision++
            PoruchLog.i("map") { "poruch style ready (${if (colors.dark) "dark" else "light"}), layers and pin images registered" }
        }
    }

    // Групування залежить лише від подій, не від selectedId: інакше кожен крок каруселі перегруповував усе.
    val pins = remember(events) { MapPins.group(events) }

    // Той самий набір удруге не пишемо: перебудова GeoJSON коштує кадру.
    val written = remember { arrayOf<Any?>(null, null) }
    LaunchedEffect(map, styleRevision, pins) {
        val style = map?.style ?: return@LaunchedEffect
        val source = style.getSourceAs<GeoJsonSource>(EventSource) ?: return@LaunchedEffect
        if (written[0] == styleRevision && written[1] === pins) return@LaunchedEffect
        written[0] = styleRevision; written[1] = pins
        source.setGeoJson(FeatureCollection.fromFeatures(pins.map { it.toFeature() }))
        PoruchLog.d("map") { "${pins.size} pins for ${events.size} events, style rev $styleRevision" }
    }

    // Картинку вибраного (~1 МБ) малюємо лише коли змінився він сам, а не на кожен крок повзунка «Встигнути з».
    val chosen = remember(selectedId, events) { selectedId?.let { id -> events.firstOrNull { it.id == id } } }
    val chosenLabel = remember(chosen) { chosen?.let { pinLabel(it) } }
    LaunchedEffect(map, styleRevision, chosen?.id, chosen?.category, chosenLabel) {
        val style = map?.style ?: return@LaunchedEffect
        if (chosen != null) style.addImage(SelectedPinIcon, stubPinBitmap(context, chosen.category, density, chosenLabel, labelTypeface(context)))
    }

    // Крок каруселі міняє лише вираз шару: GeoJSON і кластери лишаються як були.
    LaunchedEffect(map, styleRevision, selectedId, pins) {
        val style = map?.style ?: return@LaunchedEffect
        val layer = style.getLayerAs<SymbolLayer>(PinLayer) ?: return@LaunchedEffect
        val selected = if (selectedId == null || chosen == null) Expression.literal(false)
        else Expression.`in`(Expression.literal(",$selectedId,"), Expression.get("ids"))
        layer.setProperties(
            PropertyFactory.iconImage(
                Expression.switchCase(
                    selected, Expression.literal(SelectedPinIcon),
                    Expression.concat(Expression.literal("poruch-pin-"), Expression.get("category"))
                )
            ),
            PropertyFactory.symbolSortKey(Expression.switchCase(selected, Expression.literal(1), Expression.literal(0)))
        )
        style.getLayerAs<SymbolLayer>(PinCountLayer)?.setFilter(
            Expression.all(Expression.not(Expression.has("point_count")), Expression.gt(Expression.get("count"), Expression.literal(1)), Expression.not(selected))
        )
        PoruchLog.d("map") { "selected=${selectedId.shortId()}" }
    }

    // Стовпи світла над тим, що йде зараз (правило ядра `isUnderway`): щохвилини, бо події починаються й закінчуються,
    // але лише коли шар видно (мапа нахилена) і екран на передньому плані.
    val lit = beams && controller?.pitched == true
    LaunchedEffect(map, styleRevision, events, lit) {
        val source = map?.style?.getSourceAs<GeoJsonSource>(BeamSource) ?: return@LaunchedEffect
        if (!lit) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = Clock.System.now()
                source.setGeoJson(FeatureCollection.fromFeatures(events.filter { it.isUnderway(now) }.mapNotNull { it.beamFeature() }))
                delay(60_000)
            }
        }
    }

    LaunchedEffect(map, styleRevision, chosenPoint) {
        val style = map?.style ?: return@LaunchedEffect
        val source = style.getSourceAs<GeoJsonSource>(PointSource) ?: return@LaunchedEffect
        val point = chosenPoint?.let { (lat, lon) -> LatLng(lat, lon) }
        source.setGeoJson(
            FeatureCollection.fromFeatures(
                if (point == null) emptyList() else listOf(Feature.fromGeometry(Point.fromLngLat(point.longitude, point.latitude)))
            )
        )
    }

    LaunchedEffect(map, styleRevision, district) {
        val source = map?.style?.getSourceAs<GeoJsonSource>(DistrictSource) ?: return@LaunchedEffect
        val rings = district?.rings.orEmpty().map { ring -> (ring.indices step 2).map { Point.fromLngLat(ring[it], ring[it + 1]) } }
        source.setGeoJson(
            if (rings.isEmpty()) FeatureCollection.fromFeatures(emptyList())
            else FeatureCollection.fromFeature(Feature.fromGeometry(MultiLineString.fromLngLats(rings)))
        )
    }

    LaunchedEffect(map, topInset, bottomInset) {
        val ready = map ?: return@LaunchedEffect
        val top = (topInset.value * density).toInt()
        val bottom = (bottomInset.value * density).toInt()
        ready.setPadding(0, top, 0, bottom)
        ready.uiSettings.apply {
            attributionGravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
            setAttributionMargins((8 * density).toInt(), 0, 0, bottom + (8 * density).toInt())
            setCompassMargins(0, top + (8 * density).toInt(), (12 * density).toInt(), 0)
        }
    }

    LaunchedEffect(map, latitude, longitude, centerToken, district?.id) {
        val ready = map ?: return@LaunchedEffect
        val update = district?.let {
            // newLatLngBounds з одним відступом підміняє відступи мапи, і низ району ховався під каруселлю: тож свої з кожного боку.
            val margin = (DistrictMargin * density).toInt()
            val bounds = LatLngBounds.from(it.north, it.east, it.south, it.west)
            val padding = intArrayOf(margin, (topInset.value * density).toInt() + margin, margin, (bottomInset.value * density).toInt() + margin)
            // Район — «поруч»: нахиляємо, як у превʼю.
            ready.getCameraForLatLngBounds(bounds, padding)?.takeIf { depth }?.let { fit ->
                CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(fit).tilt(NearPitch).build())
            } ?: CameraUpdateFactory.newLatLngBounds(bounds, padding[0], padding[1], padding[2], padding[3])
        } ?: CameraUpdateFactory.newCameraPosition(
            // Усе місто — пласко.
            CameraPosition.Builder().target(LatLng(latitude, longitude)).zoom(centerZoom).tilt(0.0).build()
        )
        if (reducedMotion) ready.moveCamera(update) else ready.animateCamera(update, if (district != null && depth) TiltMs else 450)
        gestured = false
    }

    LaunchedEffect(map, selectedId) {
        val ready = map ?: return@LaunchedEffect
        val event = events.firstOrNull { it.id == selectedId } ?: return@LaunchedEffect
        val zoom = maxOf(ready.cameraPosition.zoom, MapZoom.street)
        val update = event.located { latitude, longitude -> CameraUpdateFactory.newLatLngZoom(LatLng(latitude, longitude), zoom) }
            ?: return@LaunchedEffect
        if (reducedMotion) ready.moveCamera(update) else ready.animateCamera(update, 420)
        gestured = false
    }

    Box(modifier.fillMaxSize()) {
        // Спільна мапа могла лишитись у попередньому контейнері.
        AndroidView(factory = { (view.parent as? ViewGroup)?.removeView(view); view }, modifier = Modifier.fillMaxSize())
    }
}

/**
 * Спершу пін, потім кластер; віддає всі події під пальцем. Події одного закладу стоять на одній точці й не розходяться за
 * жодного зуму, тож кластер, який зум не розділить, розкриваємо списком.
 */
private fun tap(map: MapLibreMap, point: LatLng, selectStack: (List<String>) -> Unit): Boolean {
    val screen = map.projection.toScreenLocation(point)
    val target = RectF(screen.x - 28f, screen.y - 28f, screen.x + 28f, screen.y + 28f)

    val pins = map.queryRenderedFeatures(target, PinLayer)
    if (pins.isNotEmpty()) {
        val ids = pins.flatMap { it.idsProperty() }.distinct()
        PoruchLog.i("map") { "pin tapped: ${pins.size} place(s), ${ids.size} event(s)" }
        selectStack(ids); return true
    }

    val cluster = map.queryRenderedFeatures(target, ClusterLayer).firstOrNull() ?: return false
    val source = map.style?.getSourceAs<GeoJsonSource>(EventSource) ?: return false
    val geometry = cluster.geometry() as? Point ?: return false
    val zoom = runCatching { source.getClusterExpansionZoom(cluster).toDouble() }.getOrNull()
    val current = map.cameraPosition.zoom

    if (zoom == null || zoom <= current + 0.1 || zoom > 19.0) {
        val leaves = runCatching { source.getClusterLeaves(cluster, CLUSTER_LEAF_LIMIT, 0) }.getOrNull()
        val ids = leaves?.features().orEmpty().flatMap { it.idsProperty() }.distinct()
        if (ids.isNotEmpty()) {
            PoruchLog.i("map") { "cluster tapped, opening ${ids.size} events in place" }
            selectStack(ids); return true
        }
    }
    PoruchLog.i("map") { "cluster tapped, expanding to zoom ${zoom?.coerceAtMost(19.0)}" }
    map.animateCamera(
        CameraUpdateFactory.newLatLngZoom(
            LatLng(geometry.latitude(), geometry.longitude()),
            (zoom ?: current + 2).coerceAtMost(19.0)
        ), 400
    )
    return true
}

private const val CLUSTER_LEAF_LIMIT = 60L

private fun Feature.idsProperty(): List<String> =
    getStringProperty("ids")?.split(",")?.filter { it.isNotBlank() }
        ?: listOfNotNull(getStringProperty("id"))

/**
 * Одна фіча — одне місце, усі його події в `ids`. Коми з обох боків — щоб шар шукав обрану подію як `,id,`, а не підрядок
 * чужого id. Від вибору фіча не залежить: його малює вираз шару.
 */
private fun VenuePin.toFeature(): Feature =
    Feature.fromGeometry(Point.fromLngLat(longitude, latitude)).apply {
        addStringProperty("id", representative.id)
        addStringProperty("ids", eventIds.joinToString(",", prefix = ",", postfix = ","))
        addStringProperty("category", representative.category.key)
        addNumberProperty("count", count)
    }

private fun iconName(category: EventCategory) = "poruch-pin-${category.key}"

/** Шрифт підпису вибраного піна: читається з ресурсів раз на процес. */
private var labelFace: Typeface? = null

private fun labelTypeface(context: Context): Typeface? = labelFace
    ?: runCatching { ResourcesCompat.getFont(context, R.font.sofia_sans_condensed_extrabold) }.getOrNull()?.also { labelFace = it }

/** «19:00 · Назва» вибраного піна; назва коротшає до 20 знаків. */
private fun pinLabel(entry: EventIndexEntry): String {
    val time = entry.startInstant?.let { clockAt(it, entry.timeZone) }
    val title = if (entry.title.length > 20) entry.title.take(19).trimEnd() + "…" else entry.title
    return listOfNotNull(time, title).joinToString(" · ")
}

private fun syncPitch(map: MapLibreMap, controller: MapController?) {
    val pitched = map.cameraPosition.tilt > 1
    if (controller != null && controller.pitched != pitched) controller.pitched = pitched
    val visibility = if (pitched) Property.VISIBLE else Property.NONE
    listOf(BuildingsLayer, BeamLayer).forEach { id ->
        map.style?.getLayer(id)?.let { if (it.visibility.value != visibility) it.setProperties(PropertyFactory.visibility(visibility)) }
    }
}

/** Без жесту нахилу: лише кнопка «3D». З міста спершу ближче, бо обʼєм видно лише між будинками. */
private fun toggle3D(map: MapLibreMap, animated: Boolean) {
    val camera = map.cameraPosition
    val pitched = camera.tilt > 1
    val target = CameraPosition.Builder(camera).tilt(if (pitched) 0.0 else NearPitch)
        .zoom(if (!pitched && camera.zoom < BuildingsZoom) BuildingsZoom + 0.5 else camera.zoom).build()
    val update = CameraUpdateFactory.newCameraPosition(target)
    if (animated) map.animateCamera(update, TiltMs) else map.moveCamera(update)
}

/** Восьмикутник ~9 м навколо мітки: основа стовпа. */
private fun EventIndexEntry.beamFeature(): Feature? = located { lat, lng ->
    val r = 9.0 / 111_320.0
    val ring = (0..8).map { i ->
        val a = i % 8 * Math.PI / 4
        Point.fromLngLat(lng + r * cos(a) / cos(Math.toRadians(lat)), lat + r * sin(a))
    }
    Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply { addStringProperty("category", category.key) }
}

private fun paintByCategory(): Expression = Expression.match(
    Expression.get("category"), Expression.color(genrePaint(EventCategory.UNKNOWN).toArgb()),
    *StackCategories.map { Expression.stop(it.key, Expression.color(genrePaint(it).toArgb())) }.toTypedArray()
)

private fun glowLayer(dark: Boolean) = CircleLayer(GlowLayer, EventSource).withProperties(
    PropertyFactory.circleColor(paintByCategory()),
    PropertyFactory.circleRadius(
        Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(11, 10f), Expression.stop(14, 34f), Expression.stop(17, 90f))
    ),
    PropertyFactory.circleBlur(1f),
    PropertyFactory.circleOpacity(if (dark) MapPaint.glowNight else MapPaint.glowDay),
    PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
    PropertyFactory.circlePitchScale(Property.CIRCLE_PITCH_SCALE_MAP)
).withFilter(Expression.not(Expression.has("point_count")))

private fun buildingsLayer(dark: Boolean) = FillExtrusionLayer(BuildingsLayer, "openmaptiles").withSourceLayer("building").withProperties(
    PropertyFactory.fillExtrusionHeight(Expression.get("render_height")),
    PropertyFactory.fillExtrusionBase(Expression.get("render_min_height")),
    PropertyFactory.fillExtrusionColor((if (dark) MapPaint.roofNight else MapPaint.roofDay).toArgb()),
    PropertyFactory.fillExtrusionOpacity(0.92f),
    PropertyFactory.visibility(Property.NONE)
).apply { minZoom = BuildingsZoom.toFloat() }

private fun beamLayer() = FillExtrusionLayer(BeamLayer, BeamSource).withProperties(
    PropertyFactory.fillExtrusionColor(paintByCategory()),
    PropertyFactory.fillExtrusionHeight(180f),
    PropertyFactory.fillExtrusionBase(0f),
    PropertyFactory.fillExtrusionOpacity(MapPaint.beam),
    PropertyFactory.fillExtrusionVerticalGradient(true),
    PropertyFactory.visibility(Property.NONE)
)

private fun tilesUrl() = BuildConfig.MAP_TILES_URL.ifBlank { MapEndpoints.TILES }
private fun glyphsUrl() = BuildConfig.MAP_GLYPHS_URL.ifBlank { MapEndpoints.GLYPHS }

private fun PoruchColors.mapTokens() = MapTokens(
    canvas = canvas.hex(), canvasTint = canvasTint.hex(), surface = surface.hex(),
    surfaceMuted = surfaceMuted.hex(), hairline = hairline.hex(), ink = ink.hex(),
    inkSecondary = inkSecondary.hex(), inkTertiary = inkTertiary.hex(), dark = dark
)

private fun androidx.compose.ui.graphics.Color.hex() = "#%06X".format(toArgb() and 0xFFFFFF)

/** Стос до трьох квитків жанрів кластера: назва картинки — `poruch-stack-` і біт на кожен жанр. */
private fun clusterLayer(colors: PoruchColors) = SymbolLayer(ClusterLayer, EventSource).withProperties(
    PropertyFactory.iconImage(
        Expression.concat(
            Expression.literal(StackPrefix),
            *StackCategories.map { Expression.toString(Expression.get("f_${it.key}")) }.toTypedArray()
        )
    ),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true),
    PropertyFactory.textField(Expression.toString(Expression.get("events"))),
    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
    PropertyFactory.textSize(15f),
    PropertyFactory.textColor(colors.canvas.toArgb()),
    PropertyFactory.textAllowOverlap(true),
    PropertyFactory.textIgnorePlacement(true)
).withFilter(Expression.has("point_count"))

/**
 * Крапки межі району — символами, а не `line-dasharray`: пунктирний шар на Android часом не малювався зовсім. Під ними —
 * підкладка [districtCasingLayer], бо на вулицях і воді тонка лінія губилась.
 */
private fun districtLayer() = SymbolLayer(DistrictLayer, DistrictSource).withProperties(
    PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
    PropertyFactory.symbolSpacing(DistrictDotSpacing),
    PropertyFactory.iconImage(DistrictDotIcon),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
)

private fun districtCasingLayer(colors: PoruchColors) = LineLayer(DistrictCasingLayer, DistrictSource).withProperties(
    PropertyFactory.lineColor(colors.surface.toArgb()),
    PropertyFactory.lineOpacity(0.7f),
    PropertyFactory.lineWidth(7f),
    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
)

private const val DistrictDot = 3.5f
private const val DistrictDotSpacing = 8f

private const val DistrictMargin = 24

/** Значок і порядок ставить ефект вибору в [EventMap]. */
private fun pinLayer() = SymbolLayer(PinLayer, EventSource).withProperties(
    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
).withFilter(Expression.not(Expression.has("point_count")))

private fun pinCountLayer(colors: PoruchColors) = SymbolLayer(PinCountLayer, EventSource).withProperties(
    PropertyFactory.textField(Expression.toString(Expression.get("count"))),
    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
    PropertyFactory.textSize(11f),
    PropertyFactory.textColor(colors.onBrand.toArgb()),
    PropertyFactory.textHaloColor(colors.brand.toArgb()),
    PropertyFactory.textHaloWidth(9f),
    // Зсув у em (кегль 11) до правого верхнього кута корінця. Не translate: той у нахилі стискався з площиною мапи, і
    // число сповзало на низ корінця.
    PropertyFactory.textOffset(arrayOf(17f / 11f, -56f / 11f)),
    PropertyFactory.textAllowOverlap(true),
    PropertyFactory.textIgnorePlacement(true)
).withFilter(
    Expression.all(
        Expression.not(Expression.has("point_count")),
        Expression.gt(Expression.get("count"), Expression.literal(1))
    )
)

private fun chosenPointLayer() = SymbolLayer(PointLayer, PointSource).withProperties(
    PropertyFactory.iconImage(ChosenPointIcon),
    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
    PropertyFactory.iconAllowOverlap(true)
)

private fun registerImages(context: Context, style: Style, colors: PoruchColors, density: Float) {
    val surface = colors.surface.toArgb()
    // З невідомою: її ключ порожній, і пін такої події бере нейтральний значок, а не зникає.
    EventCategory.entries.forEach { category -> style.addImage(iconName(category), stubPinBitmap(context, category, density)) }
    style.addImage(ChosenPointIcon, pinBitmap(context, categoryIcon(EventCategory.SOCIAL), colors.brand.toArgb(), surface, true, density))
    style.addImage(DistrictDotIcon, dotBitmap(colors.ink.toArgb(), density))
}

private fun dotBitmap(color: Int, density: Float): Bitmap {
    val size = (DistrictDot * density).toInt().coerceAtLeast(2)
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        Canvas(bitmap).drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    }
}

/**
 * Пін-корінець з превʼю: квадрат 38 жанрової фарби зі значком, ніжка й слід. З [label] — вибраний: 42, ширший, з часом і
 * назвою. Ніжка посередині картинки, бо мапа ставить центр низу на точку події.
 */
private fun stubPinBitmap(context: Context, category: EventCategory, density: Float, label: String? = null, typeface: Typeface? = null): Bitmap {
    val fill = genrePaint(category).toArgb()
    val ink = genrePrint(category).toArgb()
    val side = (if (label == null) 38f else 42f) * density
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 15f * density; this.typeface = typeface ?: Typeface.DEFAULT_BOLD }
    val textWidth = label?.let { minOf(text.measureText(it), 180f * density) + 12f * density } ?: 0f
    val stubWidth = side + textWidth
    val stem = 14f * density
    val foot = 8f * density
    val pad = 8f * density
    val width = ((stubWidth - side / 2 + pad) * 2).toInt()
    val height = (pad + side + stem + foot / 2 + 3 * density).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.density = context.resources.displayMetrics.densityDpi
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val axis = width / 2f
    val rect = RectF(axis - side / 2, pad, axis - side / 2 + stubWidth, pad + side)
    val footY = rect.bottom + stem - 3 * density + foot / 2
    paint.color = fill
    canvas.drawRect(axis - density, rect.bottom - density, axis + density, rect.bottom + stem, paint)
    paint.color = 0x40000000
    canvas.drawCircle(axis, footY, foot / 2 + 3 * density, paint)
    paint.color = fill
    canvas.drawCircle(axis, footY, foot / 2, paint)
    paint.setShadowLayer(7f * density, 0f, 6f * density, 0x59000000)
    canvas.drawRoundRect(rect, 11f * density, 11f * density, paint)
    paint.clearShadowLayer()
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f * density
    paint.color = Paper.face.copy(alpha = if (label == null) 0.5f else 1f).toArgb()
    val inner = RectF(rect).apply { inset(density, density) }
    canvas.drawRoundRect(inner, 10f * density, 10f * density, paint)
    val glyph = categoryIcon(category)
    val box = 20f * density
    canvas.save()
    canvas.translate(rect.left + (side - box) / 2, rect.centerY() - box / 2)
    canvas.scale(box / glyph.defaultWidth.value, box / glyph.defaultHeight.value)
    paint.color = ink
    glyph.root.drawInto(canvas, paint)
    canvas.restore()
    if (label != null) {
        val shown = android.text.TextUtils.ellipsize(label, android.text.TextPaint(text), textWidth - 12f * density, android.text.TextUtils.TruncateAt.END)
        val baseline = rect.centerY() - (text.ascent() + text.descent()) / 2
        canvas.drawText(shown, 0, shown.length, rect.left + side, baseline, text)
    }
    return bitmap
}

/** Стос до трьох квитків жанрів кластера з гніздом під число (88 dp, як у превʼю). */
private fun stackBitmap(context: Context, categories: List<EventCategory>, canvasColor: Int, inkColor: Int, density: Float): Bitmap {
    val size = (88f * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bitmap.density = context.resources.displayMetrics.densityDpi
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val shown = categories.ifEmpty { listOf(EventCategory.UNKNOWN) }.take(3)
    val tilts = floatArrayOf(-14f, 0f, 14f)
    val shifts = floatArrayOf(-10f, 0f, 10f)
    val center = size / 2f
    shown.forEachIndexed { index, category ->
        val slot = (index + (3 - shown.size) % 3).coerceAtMost(2)
        canvas.save()
        canvas.translate(center + shifts[index] * density, center)
        canvas.rotate(tilts[slot])
        val rect = RectF(-22f * density, -28f * density, 22f * density, 28f * density)
        paint.style = Paint.Style.FILL
        paint.color = genrePaint(category).toArgb()
        paint.setShadowLayer(7f * density, 0f, 6f * density, 0x59000000)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, paint)
        paint.clearShadowLayer()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * density
        paint.color = Paper.face.copy(alpha = 0.5f).toArgb()
        canvas.drawRoundRect(RectF(rect).apply { inset(density, density) }, 9f * density, 9f * density, paint)
        canvas.restore()
    }
    paint.style = Paint.Style.FILL
    paint.color = canvasColor
    canvas.drawCircle(center, center, 20f * density, paint)
    paint.color = inkColor
    canvas.drawCircle(center, center, 17f * density, paint)
    return bitmap
}

private fun pinBitmap(context: Context, glyph: ImageVector, hue: Int, surface: Int, selected: Boolean, density: Float): Bitmap {
    val disc = (if (selected) 46f else 38f) * density
    val pointer = 9f * density
    val pad = 6f * density
    val width = (disc + pad * 2).toInt()
    val height = (disc + pointer + pad * 2).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.density = context.resources.displayMetrics.densityDpi
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = width / 2f
    val cy = pad + disc / 2f
    val radius = disc / 2f
    paint.color = if (selected) hue else surface
    paint.setShadowLayer(5f * density, 0f, 2f * density, 0x40000000)
    canvas.drawPath(Path().apply {
        moveTo(cx - pointer * 0.6f, cy + radius - density)
        lineTo(cx, cy + radius + pointer)
        lineTo(cx + pointer * 0.6f, cy + radius - density)
        close()
    }, paint)
    canvas.drawCircle(cx, cy, radius, paint)
    paint.clearShadowLayer()
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2.5f * density
    paint.color = if (selected) surface else hue
    canvas.drawCircle(cx, cy, radius - paint.strokeWidth / 2f, paint)
    val size = (if (selected) 22f else 18f) * density
    canvas.save()
    canvas.translate(cx - size / 2f, cy - size / 2f)
    canvas.scale(size / glyph.defaultWidth.value, size / glyph.defaultHeight.value)
    paint.color = if (selected) surface else hue
    glyph.root.drawInto(canvas, paint)
    canvas.restore()
    return bitmap
}

/** Растеризує вектор для піна. Кожен підшлях малюємо як задумано: контурні гліфи заливати не можна. */
private fun VectorGroup.drawInto(canvas: Canvas, paint: Paint) {
    forEach { node: VectorNode ->
        when (node) {
            is VectorPath -> {
                if (node.stroke != null) {
                    paint.style = Paint.Style.STROKE
                    // Canvas уже масштабований під сітку гліфа, тож товщина лінії масштабується разом.
                    paint.strokeWidth = node.strokeLineWidth
                    paint.strokeCap = node.strokeLineCap.toAndroidCap()
                    paint.strokeJoin = node.strokeLineJoin.toAndroidJoin()
                } else {
                    paint.style = Paint.Style.FILL
                }
                val path = PathParser().addPathNodes(node.pathData).toPath().asAndroidPath()
                // Без even-odd внутрішні контури заливаються і гліф стає диском.
                if (node.pathFillType == PathFillType.EvenOdd) path.fillType = Path.FillType.EVEN_ODD
                canvas.drawPath(path, paint)
            }
            is VectorGroup -> node.drawInto(canvas, paint)
        }
    }
}

private fun StrokeCap.toAndroidCap() = when (this) {
    StrokeCap.Round -> Paint.Cap.ROUND
    StrokeCap.Square -> Paint.Cap.SQUARE
    else -> Paint.Cap.BUTT
}

private fun StrokeJoin.toAndroidJoin() = when (this) {
    StrokeJoin.Round -> Paint.Join.ROUND
    StrokeJoin.Bevel -> Paint.Join.BEVEL
    else -> Paint.Join.MITER
}
