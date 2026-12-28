package app.poruch.android

import android.app.ActivityManager
import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.PoruchColors
import app.poruch.domain.District
import app.poruch.domain.EventCategory
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.MapPins
import app.poruch.domain.PlaceCard
import app.poruch.domain.VenuePin
import app.poruch.domain.PoruchLog
import app.poruch.domain.shortId
import app.poruch.shared.MapEndpoints
import app.poruch.shared.MapTokens
import app.poruch.shared.latitudeUnderCard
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
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.time.Clock
import app.poruch.android.ui.clockAt

data class MapBounds(val south: Double, val west: Double, val north: Double, val east: Double)

internal const val EventSource = "poruch-events"
internal const val RingSource = "poruch-places"
internal const val RingLayer = "poruch-places"
internal const val PointSource = "poruch-point"
internal const val ClusterLayer = "poruch-cluster"
internal const val PinLayer = "poruch-pin"
internal const val PinCountLayer = "poruch-pin-count"
internal const val PointLayer = "poruch-point-pin"
internal const val ChosenPointIcon = "poruch-chosen"
internal const val DistrictSource = "poruch-district"
internal const val DistrictCasingLayer = "poruch-district-casing"
internal const val DistrictLayer = "poruch-district-line"
internal const val DistrictDotIcon = "poruch-district-dot"
internal const val GlowLayer = "poruch-glow"
internal const val BuildingsLayer = "poruch-buildings-3d"
internal const val BeamSource = "poruch-beams"
internal const val BeamLayer = "poruch-beams"
private const val SelectedPinIcon = "poruch-pin-selected"
internal const val StackPrefix = "poruch-stack-"
/** Нахил «поруч» з превʼю: 58°, 900 мс; обʼєм видно лише між будинками, з zoom 14. */
private const val NearPitch = 58.0
private const val TiltMs = 900
internal const val BuildingsZoom = 14.0
/** Порядок бітів у назві стосу кластера. */
internal val StackCategories = EventCategory.selectable
/** Радіус кластера в dp, той самий, що на iOS: під ширину квитка-кластера (46 × до 1,3). */
private const val ClusterRadius = 60
/** Наскільки палець може схибити, dp: стільки ж на iOS. */
private const val TapReach = 26f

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
    /** Кільця місць без події, разом із [openPlace]: лише велика «Мапа». */
    places: List<PlaceCard> = emptyList(),
    openPlace: PlaceCard? = null,
    /** Інкремент везе камеру до [openPlace]. */
    placeFocus: Int = 0,
    onSelectPlace: (String) -> Unit = {},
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
    val latestPlace by rememberUpdatedState(onSelectPlace)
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
        val click = MapLibreMap.OnMapClickListener { point -> ready?.let { tap(it, point, density, latestStack, latestPlace) } ?: false }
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
            style.addSource(GeoJsonSource(RingSource, FeatureCollection.fromFeatures(emptyList())))
            style.addSource(GeoJsonSource(PointSource, FeatureCollection.fromFeatures(emptyList())))
            style.addSource(GeoJsonSource(DistrictSource, FeatureCollection.fromFeatures(emptyList())))
            // Межа під пінами: піни району лишаються над нею.
            style.addLayer(districtCasingLayer(colors))
            style.addLayer(districtLayer())
            style.addLayer(ringLayer(colors))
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

    LaunchedEffect(map, styleRevision, places, openPlace?.id) {
        val source = map?.style?.getSourceAs<GeoJsonSource>(RingSource) ?: return@LaunchedEffect
        source.setGeoJson(FeatureCollection.fromFeatures(places.map { it.toFeature(open = it.id == openPlace?.id) }))
        PoruchLog.d("map") { "${places.size} places" }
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

    // Після міста й вибраної події: картка з «Ви стежите» могла щойно змінити місто, і останнє слово за нею.
    LaunchedEffect(map, placeFocus) {
        val ready = map ?: return@LaunchedEffect
        val place = openPlace?.place?.takeIf { placeFocus > 0 } ?: return@LaunchedEffect
        val zoom = maxOf(ready.cameraPosition.zoom, MapZoom.street)
        val latitude = latitudeUnderCard(place.latitude, (ready.height / density).toDouble(), zoom)
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(latitude, place.longitude), zoom)
        if (reducedMotion) ready.moveCamera(update) else ready.animateCamera(update, 420)
        gestured = false
    }

    Box(modifier.fillMaxSize()) {
        // Спільна мапа могла лишитись у попередньому контейнері.
        AndroidView(factory = { (view.parent as? ViewGroup)?.removeView(view); view }, modifier = Modifier.fillMaxSize())
    }
}

/** Спершу точно під пальцем, потім довкола: інакше мітка перехоплювала б дотик до кільця поруч із нею. */
private fun tap(
    map: MapLibreMap, point: LatLng, density: Float, selectStack: (List<String>) -> Unit, selectPlace: (String) -> Unit
): Boolean {
    val screen = map.projection.toScreenLocation(point)
    val reach = TapReach * density
    val around = RectF(screen.x - reach, screen.y - reach, screen.x + reach, screen.y + reach)
    return hit(map, screen, selectStack, selectPlace) { map.queryRenderedFeatures(screen, it) } ||
        hit(map, screen, selectStack, selectPlace) { map.queryRenderedFeatures(around, it) }
}

/**
 * Пін, потім кластер, потім кільце місця; з пінів віддає всі події під пальцем. Події одного закладу стоять на одній точці й
 * не розходяться за жодного зуму, тож кластер, який зум не розділить, розкриваємо списком.
 */
private fun hit(
    map: MapLibreMap, screen: PointF, selectStack: (List<String>) -> Unit, selectPlace: (String) -> Unit, find: (String) -> List<Feature>
): Boolean {
    val pins = find(PinLayer)
    if (pins.isNotEmpty()) {
        val ids = pins.flatMap { it.idsProperty() }.distinct()
        PoruchLog.i("map") { "pin tapped: ${pins.size} place(s), ${ids.size} event(s)" }
        selectStack(ids); return true
    }

    val cluster = find(ClusterLayer).firstOrNull()
    if (cluster == null) {
        val ring = find(RingLayer).minByOrNull { ring ->
            (ring.geometry() as? Point)?.let { map.projection.toScreenLocation(LatLng(it.latitude(), it.longitude())) }
                ?.let { hypot(it.x - screen.x, it.y - screen.y) } ?: Float.MAX_VALUE
        }
        val id = ring?.getStringProperty("id") ?: return false
        PoruchLog.i("map") { "place tapped: ${id.shortId()}" }
        selectPlace(id); return true
    }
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

private fun PlaceCard.toFeature(open: Boolean): Feature =
    Feature.fromGeometry(Point.fromLngLat(place.longitude, place.latitude)).apply {
        addStringProperty("id", id)
        addStringProperty("category", genre.key)
        addBooleanProperty("open", open)
    }

/** «19:00 · Назва» вибраного піна, у виставки лише назва; назва коротшає до 20 знаків. */
private fun pinLabel(entry: EventIndexEntry): String {
    val time = entry.startInstant?.takeIf { !entry.isMultiDay }?.let { clockAt(it, entry.timeZone) }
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

private fun tilesUrl() = BuildConfig.MAP_TILES_URL.ifBlank { MapEndpoints.TILES }
private fun glyphsUrl() = BuildConfig.MAP_GLYPHS_URL.ifBlank { MapEndpoints.GLYPHS }

private fun PoruchColors.mapTokens() = MapTokens(
    canvas = canvas.hex(), canvasTint = canvasTint.hex(), surface = surface.hex(),
    surfaceMuted = surfaceMuted.hex(), hairline = hairline.hex(), ink = ink.hex(),
    inkSecondary = inkSecondary.hex(), inkTertiary = inkTertiary.hex(), dark = dark
)

private const val DistrictMargin = 24
