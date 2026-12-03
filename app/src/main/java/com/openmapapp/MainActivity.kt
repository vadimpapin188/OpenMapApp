
package com.openmapapp

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject

class MainActivity : Activity(), LocationListener {

    private lateinit var webView: WebView
    private lateinit var locationManager: LocationManager

    private var lastLocation: Location? = null
    private var mapReady = false
    private var permissionRequested = false
    private var pendingDestination: String? = null

    companion object {
        private const val LOCATION_PERMISSION_REQUEST = 100
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        locationManager =
            getSystemService(LOCATION_SERVICE) as LocationManager

        webView = WebView(this)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.loadsImagesAutomatically = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = true

        webView.webChromeClient = WebChromeClient()

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                mapReady = true

                lastLocation?.let {
                    sendLocation(it)
                }

                pendingDestination?.let {
                    sendDestination(it)
                    pendingDestination = null
                }
            }
        }

        webView.addJavascriptInterface(
            MapBridge(),
            "Android"
        )

        setContentView(webView)

        webView.loadDataWithBaseURL(
            "https://openmapapp.local/",
            mapHtml,
            "text/html",
            "UTF-8",
            null
        )

        handleNavigationIntent(intent)

        requestLocation()
    }

    // Получение GPS и последней известной позиции
    private fun requestLocation() {

        val fineGranted = checkSelfPermission(
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseGranted = checkSelfPermission(
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineGranted && !coarseGranted) {

            if (!permissionRequested) {
                permissionRequested = true

                requestPermissions(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ),
                    LOCATION_PERMISSION_REQUEST
                )
            }

            return
        }

        try {

            // Сначала используем последнюю известную позицию.
            val providers = locationManager.getProviders(true)

            var bestLocation: Location? = null

            for (provider in providers) {

                val location =
                    locationManager.getLastKnownLocation(provider)

                if (location != null) {

                    if (
                        bestLocation == null ||
                        location.accuracy < bestLocation.accuracy
                    ) {
                        bestLocation = location
                    }
                }
            }

            if (bestLocation != null) {
                lastLocation = bestLocation
                sendLocation(bestLocation)
            }

            // Получаем новые координаты.
            if (
                fineGranted &&
                locationManager.isProviderEnabled(
                    LocationManager.GPS_PROVIDER
                )
            ) {

                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    0f,
                    this
                )
            }

            // Сетевое определение местоположения.
            if (
                locationManager.isProviderEnabled(
                    LocationManager.NETWORK_PROVIDER
                )
            ) {

                locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    1000L,
                    0f,
                    this
                )
            }

        } catch (e: SecurityException) {

            Toast.makeText(
                this,
                "Нет разрешения на геолокацию",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onLocationChanged(location: Location) {

        lastLocation = location

        sendLocation(location)
    }

    private fun sendLocation(location: Location) {

        if (!mapReady) return

        val speed = if (location.hasSpeed()) {
            location.speed * 3.6f
        } else {
            0f
        }

        val accuracy = location.accuracy

        val javascript = """
            updateLocation(
                ${location.latitude},
                ${location.longitude},
                ${speed},
                ${accuracy}
            );
        """.trimIndent()

        runOnUiThread {
            webView.evaluateJavascript(javascript, null)
        }
    }

    // Поддержка Android-намерений
    private fun handleNavigationIntent(intent: Intent?) {

        if (intent == null) return

        val data: Uri = intent.data ?: return

        val scheme = data.scheme ?: return

        var destination: String? = null

        when (scheme) {

            "geo" -> {

                val query = data.getQueryParameter("q")

                if (!query.isNullOrBlank()) {
                    destination = query
                } else {

                    val coordinates = data.schemeSpecificPart
                        ?.substringBefore("?")

                    if (
                        coordinates != null &&
                        coordinates != "0,0"
                    ) {
                        destination = coordinates
                    }
                }
            }

            "google.navigation" -> {

                destination = data.getQueryParameter("q")
            }
        }

        if (!destination.isNullOrBlank()) {

            if (mapReady) {
                sendDestination(destination)
            } else {
                pendingDestination = destination
            }
        }
    }

    private fun sendDestination(destination: String) {

        val safeDestination = JSONObject.quote(destination)

        webView.evaluateJavascript(
            "openExternalDestination($safeDestination);",
            null
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {

        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == LOCATION_PERMISSION_REQUEST) {

            permissionRequested = false

            requestLocation()
        }
    }

    override fun onResume() {
        super.onResume()
        requestLocation()
    }

    override fun onPause() {
        super.onPause()

        try {
            locationManager.removeUpdates(this)
        } catch (_: SecurityException) {
        }
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    inner class MapBridge {

        @JavascriptInterface
        fun centerLocation() {

            val location = lastLocation ?: return

            runOnUiThread {

                webView.evaluateJavascript(
                    "centerOnUser();",
                    null
                )
            }
        }
    }

    // HTML и JavaScript карты
    private val mapHtml = """
<!DOCTYPE html>
<html>
<head>
<meta charset="UTF-8">

<meta name="viewport"
content="width=device-width, initial-scale=1.0, maximum-scale=1.0">

<title>OpenMapApp</title>

<link rel="stylesheet" href="https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.css"/>

<script src="https://cdn.jsdelivr.net/npm/maplibre-gl@4.7.1/dist/maplibre-gl.js" onerror="this.onerror=null;this.src='https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.js'"></script>

<style>
* { box-sizing: border-box; }
html, body {
    margin: 0; padding: 0; width: 100%; height: 100%;
    font-family: Arial, sans-serif; overflow: hidden;
}
#map { width: 100%; height: 100%; }

/* Карта — главный экран. Каждый элемент управления живёт отдельно. */
.float-card {
    position: absolute; z-index: 1000;
    background: rgba(255,255,255,.96);
    border: 1px solid rgba(20,35,55,.10);
    box-shadow: 0 3px 14px rgba(0,0,0,.16);
    backdrop-filter: blur(10px);
    -webkit-backdrop-filter: blur(10px);
}
#brand {
    position: absolute; z-index: 1001; top: max(12px, env(safe-area-inset-top));
    left: 12px; padding: 7px 11px; border-radius: 10px;
    color: #051937; font-size: 13px; font-weight: 800; letter-spacing: .2px;
}
#searchBox {
    position: absolute; z-index: 1000; top: max(48px, calc(env(safe-area-inset-top) + 42px));
    left: 12px; right: 76px; max-width: 420px;
    display: flex; align-items: center; gap: 5px;
    padding: 5px; border-radius: 13px;
}
input {
    min-width: 0; width: 100%; padding: 10px 9px;
    border: 0; outline: none; background: transparent;
    font-size: 14px; color: #172337;
}
#searchBox button {
    flex: 0 0 auto; padding: 10px 13px; border-radius: 9px;
}
button {
    border: 0; background: #1976d2; color: white;
    font-size: 13px; font-weight: 600; cursor: pointer;
}
#speed {
    position: absolute; z-index: 1000;
    top: max(12px, env(safe-area-inset-top)); right: 12px;
    min-width: 56px; padding: 9px 10px; border-radius: 12px;
    text-align: center; font-size: 20px; font-weight: 800; color: #051937;
}
#speed small { display: block; margin-top: 1px; font-size: 10px; font-weight: 500; color: #657184; }
#routeBox {
    position: absolute; z-index: 1000; left: 12px; bottom: max(18px, env(safe-area-inset-bottom));
    width: min(340px, calc(100% - 88px)); padding: 6px;
    display: flex; align-items: center; gap: 5px; border-radius: 13px;
}
#routeBox input { font-size: 13px; }
#routeTools { position:absolute; z-index:1000; left:12px; bottom:max(72px, calc(env(safe-area-inset-bottom) + 66px)); display:flex; gap:6px; }
#routeTools button { border-radius:10px; padding:9px 12px; font-size:12px; }
#placesPanel { position:absolute; z-index:1100; left:12px; bottom:max(118px, calc(env(safe-area-inset-bottom) + 112px)); width:min(310px, calc(100% - 24px)); max-height:42vh; overflow:auto; padding:10px; border-radius:13px; background:rgba(255,255,255,.97); box-shadow:0 3px 14px #0003; color:#334155; font-size:13px; }
.place-row { display:flex; align-items:center; gap:6px; margin-top:6px; }
.place-row button { flex:1; text-align:left; background:#eef4fb; color:#123; padding:9px; border-radius:8px; }
.place-row .remove-place { flex:0 0 auto; color:#b91c1c; }
#routeBox button { flex: 0 0 auto; padding: 11px 10px; border-radius: 9px; }
#locate {
    position: absolute; z-index: 1000; right: 14px;
    bottom: max(20px, env(safe-area-inset-bottom));
    width: 48px; height: 48px; border-radius: 50%;
    font-size: 23px; box-shadow: 0 3px 12px #0003;
}
#status {
    position: absolute; z-index: 1000; left: 12px;
    bottom: max(78px, calc(env(safe-area-inset-bottom) + 70px));
    max-width: min(68%, 300px); padding: 7px 10px;
    border-radius: 9px; color: #475569; font-size: 11px;
}
#offlineInfo {
    position: absolute; z-index: 1000; right: 12px;
    bottom: max(78px, calc(env(safe-area-inset-bottom) + 70px));
    max-width: 45%; padding: 7px 9px; border-radius: 9px;
    color: #64748b; font-size: 10px; text-align: center;
}
#routeInfo {
    position: absolute; z-index: 1001; left: 12px;
    bottom: max(130px, calc(env(safe-area-inset-bottom) + 122px));
    max-width: min(78%, 340px); padding: 7px 10px;
    border-radius: 9px; background: rgba(255,255,255,.96);
    box-shadow: 0 2px 10px #0002; color: #334155; font-size: 11px;
}

/* Через 4 секунды бездействия интерфейс освобождает карту. */
#brand, #searchBox, #routeBox, #routeTools, #placesPanel, #status, #offlineInfo, #routeInfo {
    transition: transform .38s cubic-bezier(.2,.75,.25,1),
                opacity .28s ease;
    will-change: transform, opacity;
}
body.controls-hidden #brand,
body.controls-hidden #searchBox,
body.controls-hidden #routeBox,
body.controls-hidden #routeTools,
body.controls-hidden #placesPanel,
body.controls-hidden #status,
body.controls-hidden #offlineInfo,
body.controls-hidden #routeInfo {
    transform: translateX(calc(-100vw - 40px));
    opacity: 0;
    pointer-events: none;
}
#speed, #locate {
    transition: transform .25s ease, opacity .25s ease;
}

/* Новые режимы: автомобильный интерфейс и ночная карта */
body.night { background:#101827; color:#e5edf7; }
body.night .float-card, body.night #placesPanel { background:rgba(19,31,49,.96); color:#e5edf7; border-color:#34445b; }
body.night input { color:#f8fafc; }
body.night input::placeholder { color:#aab7c8; }
body.night #brand, body.night #speed { color:#e5edf7; }
body.car-mode #searchBox, body.car-mode #routeBox { min-height:64px; }
body.car-mode input { font-size:19px; padding:14px 10px; }
body.car-mode button { font-size:16px; padding:15px 14px; }
body.car-mode #locate { width:64px; height:64px; font-size:30px; }
body.car-mode #routeTools button { font-size:14px; padding:13px 14px; }
#extraTools { position:absolute; z-index:1000; top:max(94px,calc(env(safe-area-inset-top) + 88px)); right:12px; display:flex; flex-direction:column; gap:6px; }
#extraTools button { border-radius:10px; padding:9px 11px; box-shadow:0 2px 8px #0002; }
#compass { position:absolute; z-index:1000; top:max(150px,calc(env(safe-area-inset-top) + 144px)); right:14px; width:42px; height:42px; border-radius:50%; display:grid; place-items:center; font-size:25px; }
#poiPanel { position:absolute; z-index:1100; top:max(205px,calc(env(safe-area-inset-top) + 198px)); right:12px; width:min(260px,75vw); max-height:35vh; overflow:auto; padding:10px; border-radius:12px; background:#fff; color:#263449; box-shadow:0 3px 14px #0003; font-size:12px; }
body.night #poiPanel { background:#19283d; color:#e5edf7; }
#quickPlaces { position:absolute; z-index:1000; left:12px; top:max(94px,calc(env(safe-area-inset-top) + 88px)); display:flex; gap:6px; }
#quickPlaces button { border-radius:9px; padding:9px 10px; }
#alternatives { display:flex; flex-wrap:wrap; gap:5px; margin-top:7px; }
#alternatives button { border-radius:8px; padding:7px 9px; font-size:11px; }
#brand, #searchBox, #routeBox, #routeTools, #placesPanel, #status, #offlineInfo, #routeInfo, #extraTools, #compass, #poiPanel, #quickPlaces { transition:transform .38s cubic-bezier(.2,.75,.25,1),opacity .28s ease; }
body.controls-hidden #extraTools, body.controls-hidden #compass, body.controls-hidden #poiPanel, body.controls-hidden #quickPlaces { transform:translateX(calc(100vw + 40px)); opacity:0; pointer-events:none; }
@media (orientation:landscape), (min-width:700px) { #extraTools { top:12px; right:90px; flex-direction:row; } #compass { top:62px; right:18px; } #quickPlaces { top:12px; left:190px; } #poiPanel { top:110px; right:12px; } }

.maplibregl-ctrl-attrib { font-size: 9px !important; }
@media (orientation: landscape), (min-width: 700px) {
    #brand { top: 12px; left: 12px; }
    #searchBox { top: 48px; left: 12px; right: auto; width: 350px; }
    #speed { top: 12px; right: 12px; }
    #routeBox { left: 12px; bottom: 18px; width: 350px; }
    #status { left: 12px; bottom: 78px; }
    #offlineInfo { left: 12px; right: auto; bottom: 110px; }
    #routeInfo { left: 12px; bottom: 154px; }
    #locate { right: 18px; bottom: 22px; }
}
</style>
</head>

<body>

<div id="map"></div>

<div id="brand" class="float-card">OpenMapApp</div>

<div id="searchBox" class="float-card">
    <input id="search" placeholder="Поиск места..." aria-label="Поиск места">
    <button onclick="searchPlaces()">Найти</button>
</div>

<div id="speed" class="float-card">
    0 <small>км/ч</small>
</div>

<div id="status" class="float-card">Загрузка карты...</div>
<div id="offlineInfo" class="float-card">Офлайн-кэш: загрузка...</div>
<div id="routeInfo" style="display:none"></div>

<div id="routeBox" class="float-card">
    <input id="destination" placeholder="Куда построить маршрут?" aria-label="Куда построить маршрут">
    <button onclick="buildRoute()">Маршрут</button>
</div>

<div id="routeTools">
    <button onclick="saveFavorite()">☆ Сохранить место</button>
    <button onclick="togglePlaces()">★ Мои места</button>
    <button onclick="clearRoute()">× Сброс</button>
</div>
<div id="placesPanel" style="display:none"></div>


<div id="quickPlaces">
  <button onclick="quickPlace('home')">⌂ Дом</button>
  <button onclick="quickPlace('work')">▣ Работа</button>
</div>
<div id="extraTools">
  <button onclick="toggleCarMode()">🚗 Авто</button>
  <button onclick="toggleNight()">🌙 Тема</button>
  <button onclick="findNearby()">⛽ Рядом</button>
</div>
<div id="compass" class="float-card" title="Компас">↑</div>
<div id="poiPanel" style="display:none"></div>

<button id="locate" onclick="centerOnUser()">◎</button>

<script>


// MapLibre GL JS: векторная карта с перспективой и 3D-зданиями.
const mapLibre = new maplibregl.Map({
    container: 'map',
    style: 'https://tiles.openfreemap.org/styles/liberty',
    center: [76.9674, 52.2871],
    zoom: 13,
    pitch: 48,
    bearing: 0,
    maxPitch: 75,
    attributionControl: true,
    antialias: true
});
mapLibre.addControl(new maplibregl.NavigationControl({showCompass:true, showZoom:false}), 'top-right');

let followingUser = true;
let mapLoaded = false;
mapLibre.on('load', () => {
    mapLoaded = true;
    add3DBuildings();
    const status = document.getElementById('status');
    if (status) status.innerText = 'Карта загружена';
});
mapLibre.on('error', (event) => {
    const detail = event && event.error && event.error.message ? event.error.message : 'неизвестная ошибка';
    console.error('MapLibre error:', detail, event);
    const status = document.getElementById('status');
    if (status && !mapLoaded) status.innerText = 'Ошибка загрузки карты: ' + detail;
});
mapLibre.on('dragstart', () => { followingUser = false; });

function add3DBuildings() {
    if (!mapLibre.getSource('openmaptiles') || mapLibre.getLayer('openmapapp-3d-buildings')) return;
    const layers = mapLibre.getStyle().layers || [];
    const firstSymbol = layers.find(layer => layer.type === 'symbol');
    mapLibre.addLayer({
        id: 'openmapapp-3d-buildings',
        source: 'openmaptiles',
        'source-layer': 'building',
        type: 'fill-extrusion',
        minzoom: 14,
        filter: ['all', ['!=', ['get', 'hide_3d'], true]],
        paint: {
            'fill-extrusion-color': ['interpolate', ['linear'], ['coalesce', ['get', 'render_height'], 8], 0, '#d8dce2', 30, '#b8c3d2', 100, '#8fa4bd'],
            'fill-extrusion-height': ['max', 3, ['coalesce', ['get', 'render_height'], ['get', 'height'], 8]],
            'fill-extrusion-base': ['coalesce', ['get', 'render_min_height'], ['get', 'min_height'], 0],
            'fill-extrusion-opacity': 0.88
        }
    }, firstSymbol ? firstSymbol.id : undefined);
}

const map = {
    on: (event, callback) => { mapLibre.on(event, callback); return map; },
    setView: (latlon, zoom) => { mapLibre.easeTo({center:[latlon[1],latlon[0]], zoom, pitch: document.body.classList.contains('car-mode') ? 58 : 42, duration:450}); return map; },
    getZoom: () => mapLibre.getZoom(),
    getBounds: () => {
        const b=mapLibre.getBounds();
        return {getSouth:()=>b.getSouth(),getWest:()=>b.getWest(),getNorth:()=>b.getNorth(),getEast:()=>b.getEast()};
    },
    fitBounds: (bounds) => { mapLibre.fitBounds(bounds,{padding:55,duration:500,maxZoom:16}); return map; },
    latLngToLayerPoint: (p) => { const q=mapLibre.project([p[1],p[0]]); return {x:q.x,y:q.y}; },
    layerPointToLatLng: (p) => { const q=mapLibre.unproject([p[0],p[1]]); return [q.lat,q.lng]; },
    removeLayer: (layer) => { if(layer && layer.remove) layer.remove(); }
};

function makeFeatureLayer(id, type, data, paint, layout) {
    let attached=false;
    const sourceId=id+'-source';
    const layerId=id+'-layer';
    const layer={
        addTo: () => {
            const add=()=>{
                if(mapLibre.getLayer(layerId)) mapLibre.removeLayer(layerId);
                if(mapLibre.getSource(sourceId)) mapLibre.removeSource(sourceId);
                mapLibre.addSource(sourceId,{type:'geojson',data});
                mapLibre.addLayer({id:layerId,type,source:sourceId,paint:paint||{},layout:layout||{}});
                attached=true;
            };
            if(mapLoaded) add(); else mapLibre.once('load',add);
            return layer;
        },
        setData: (next) => { data=next; const src=mapLibre.getSource(sourceId); if(src) src.setData(next); },
        remove: () => {
            if(mapLibre.getLayer(layerId)) mapLibre.removeLayer(layerId);
            if(mapLibre.getSource(sourceId)) mapLibre.removeSource(sourceId);
            attached=false;
        }
    };
    return layer;
}
function pointFeature(latlon) {
    return {type:'Feature',properties:{},geometry:{type:'Point',coordinates:[latlon[1],latlon[0]]}};
}
function circlePolygon(latlon,radius) {
    const coords=[]; const lat=latlon[0]*Math.PI/180;
    for(let i=0;i<=64;i++){const a=i*Math.PI/32;coords.push([latlon[1]+(radius*Math.cos(a))/(111320*Math.cos(lat)),latlon[0]+(radius*Math.sin(a))/111320]);}
    return {type:'Feature',properties:{},geometry:{type:'Polygon',coordinates:[coords]}};
}
class MapMarker {
    constructor(latlon, options={}) {
        this.latlon=latlon; this.options=options;
        const el=document.createElement('div');
        el.style.width=(options.radius?options.radius*2:24)+'px';
        el.style.height=(options.radius?options.radius*2:24)+'px';
        el.style.borderRadius='50%';
        el.style.background=options.fillColor||'#1976d2';
        el.style.border=(options.weight||2)+'px solid '+(options.color||'#fff');
        el.style.boxShadow='0 1px 5px #0006';
        this.marker=new maplibregl.Marker({element:el,anchor:'center'}).setLngLat([latlon[1],latlon[0]]);
    }
    addTo(){this.marker.addTo(mapLibre);return this;}
    setLatLng(p){this.latlon=p;this.marker.setLngLat([p[1],p[0]]);return this;}
    bindPopup(html){this.popup=new maplibregl.Popup({offset:18}).setHTML(String(html));return this;}
    openPopup(){if(this.popup)this.marker.setPopup(this.popup).togglePopup();return this;}
    remove(){this.marker.remove();}
}
class MapCircle {
    constructor(latlon, options={}) {
        this.id='circle-'+Math.random().toString(36).slice(2);
        this.layer=makeFeatureLayer(this.id,'fill', {type:'FeatureCollection',features:[circlePolygon(latlon,options.radius||10)]},
            {'fill-color':options.fillColor||options.color||'#1976d2','fill-opacity':options.fillOpacity==null?0.15:options.fillOpacity,'fill-outline-color':options.color||'#1976d2'});
    }
    addTo(){this.layer.addTo();return this;}
    remove(){this.layer.remove();}
}
class MapGeoJson {
    constructor(data,options={}) {
        const geometry=data.type==='Feature'?data.geometry:data;
        const collection={type:'FeatureCollection',features:[{type:'Feature',properties:{},geometry}]};
        this.id='geo-'+Math.random().toString(36).slice(2);
        this.layer=makeFeatureLayer(this.id,'line',collection,{'line-color':options.style?.color||'#1976d2','line-width':options.style?.weight||5,'line-opacity':options.style?.opacity||0.95});
    }
    addTo(){this.layer.addTo();return this;}
    getBounds(){
        const src=mapLibre.getSource(this.id+'-source');
        const geom=this.layerData;
        const coords=[];
        const walk=v=>{if(Array.isArray(v)&&typeof v[0]==='number'&&typeof v[1]==='number')coords.push(v);else if(Array.isArray(v))v.forEach(walk);};
        if(geom)walk(geom.coordinates);
        if(!coords.length)return mapLibre.getBounds();
        const b=new maplibregl.LngLatBounds(coords[0],coords[0]);coords.forEach(c=>b.extend(c));return b;
    }
    remove(){this.layer.remove();}
}
class MapLine {
    constructor(lines,options={}) {
        this.id='line-'+Math.random().toString(36).slice(2);
        const geometry={type:'MultiLineString',coordinates:lines.map(line=>line.map(p=>[p[1],p[0]]))};
        this.layer=makeFeatureLayer(this.id,'line',{type:'Feature',properties:{},geometry},{'line-color':options.color||'#777','line-width':options.weight||1,'line-opacity':options.opacity||0.8});
    }
    addTo(){this.layer.addTo();return this;}
    remove(){this.layer.remove();}
}
class MapGroup {
    constructor(){this.items=[];}
    addTo(){return this;}
    addLayer(item){this.items.push(item);item.addTo(map);return this;}
    clearLayers(){this.items.forEach(item=>item.remove());this.items=[];}
}
const L = {
    circleMarker:(p,o)=>new MapMarker(p,o),
    marker:(p)=>new MapMarker(p),
    circle:(p,o)=>new MapCircle(p,o),
    geoJSON:(data,o)=>{const g=new MapGeoJson(data,o);g.layerData=data.type==='Feature'?data.geometry:data;return g;},
    polyline:(lines,o)=>new MapLine(lines,o),
    layerGroup:()=>new MapGroup()
};
function updateOfflineStatus(){
    document.getElementById('offlineInfo').innerText = navigator.onLine ? 'Векторная карта • онлайн' : 'Нет сети • карта может быть недоступна';
}

let userMarker = null;
let accuracyCircle = null;
let routeLayer = null;
let poiLayer = L.layerGroup().addTo(map);
let availableRoutes = [];
let selectedRouteIndex = 0;
let deviceHeading = 0;

let userPosition = null;
let currentCity = "";
let currentCountry = "";
let cityLookupAttempted = false;

// Компактные элементы управления остаются независимыми и не перекрывают центр карты.

// Направления движения по данным OSM (тег oneway).
// Для двухсторонней дороги рисуются две тонкие параллельные серые линии,
// для односторонней — одна линия в разрешённом направлении.
let roadDirectionLayer = L.layerGroup().addTo(map);
let roadRequestTimer = null;
let roadRequestController = null;

function offsetRoad(coords, meters) {
    return coords.map((point, index) => {
        const prev = coords[Math.max(0, index - 1)];
        const next = coords[Math.min(coords.length - 1, index + 1)];
        const lat = point[1] * Math.PI / 180;
        const dx = (next[0] - prev[0]) * Math.cos(lat);
        const dy = next[1] - prev[1];
        const length = Math.sqrt(dx * dx + dy * dy) || 1;
        const offsetLat = (dx / length) * meters / 111320;
        const offsetLon = (-dy / length) * meters / (111320 * Math.cos(lat));
        return [point[0] + offsetLon, point[1] + offsetLat];
    });
}

function addDirectionMarks(coords) {
    const marks = [];
    const spacing = 30;
    const arrowLength = 6;
    const halfWidth = 3;
    let distanceToNext = 12;

    for (let i = 1; i < coords.length; i++) {
        const a = map.latLngToLayerPoint([coords[i - 1][1], coords[i - 1][0]]);
        const b = map.latLngToLayerPoint([coords[i][1], coords[i][0]]);
        const dx = b.x - a.x;
        const dy = b.y - a.y;
        const length = Math.sqrt(dx * dx + dy * dy);
        if (length < 1) continue;

        const ux = dx / length;
        const uy = dy / length;
        const px = -uy;
        const py = ux;
        let travelled = distanceToNext;

        while (travelled < length) {
            const x = a.x + ux * travelled;
            const y = a.y + uy * travelled;
            const tip = map.layerPointToLatLng([x, y]);
            const left = map.layerPointToLatLng([
                x - ux * arrowLength + px * halfWidth,
                y - uy * arrowLength + py * halfWidth
            ]);
            const right = map.layerPointToLatLng([
                x - ux * arrowLength - px * halfWidth,
                y - uy * arrowLength - py * halfWidth
            ]);
            marks.push([left, tip, right]);
            travelled += spacing;
        }

        distanceToNext = travelled - length;
    }

    if (marks.length) {
        roadDirectionLayer.addLayer(L.polyline(marks, {
            color: '#73777d',
            weight: 1,
            opacity: 0.78,
            lineCap: 'round',
            lineJoin: 'round',
            interactive: false
        }));
    }
}

function drawRoadDirections(elements) {
    roadDirectionLayer.clearLayers();
    let drawn = 0;

    elements.forEach(way => {
        if (!way.geometry || way.geometry.length < 2 || drawn > 900) return;

        const coords = way.geometry.map(p => [p.lon, p.lat]);
        const oneway = String((way.tags || {}).oneway || '').toLowerCase();

        if (oneway === 'yes' || oneway === '1' || oneway === 'true') {
            addDirectionMarks(coords);
        } else if (oneway === '-1') {
            addDirectionMarks(coords.slice().reverse());
        } else {
            addDirectionMarks(offsetRoad(coords, 2.2));
            addDirectionMarks(offsetRoad(coords.slice().reverse(), 2.2));
        }
        drawn++;
    });
}

async function loadRoadDirections() {
    const bounds = map.getBounds();
    const south = bounds.getSouth();
    const west = bounds.getWest();
    const north = bounds.getNorth();
    const east = bounds.getEast();

    // Ограничиваем размер запроса, чтобы не перегружать Overpass.
    if ((north - south) * (east - west) > 0.035 || map.getZoom() < 14) {
        roadDirectionLayer.clearLayers();
        return;
    }

    if (roadRequestController) roadRequestController.abort();
    roadRequestController = new AbortController();

    const query = '[out:json][timeout:15];way["highway"]('
        + south + ',' + west + ',' + north + ',' + east
        + ');out geom;';
    try {
        const response = await fetch('https://overpass-api.de/api/interpreter', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: 'data=' + encodeURIComponent(query),
            signal: roadRequestController.signal
        });
        if (!response.ok) throw new Error('Overpass HTTP ' + response.status);
        const data = await response.json();
        drawRoadDirections(data.elements || []);
    } catch (error) {
        if (error.name !== 'AbortError') {
            console.log('Не удалось загрузить направления дорог:', error);
        }
    }
}

map.on('moveend', () => {
    clearTimeout(roadRequestTimer);
    roadRequestTimer = setTimeout(loadRoadDirections, 650);
});

window.addEventListener('online', () => {
    document.getElementById('status').innerText = 'Соединение восстановлено';
    loadRoadDirections();
});
window.addEventListener('offline', () => {
    document.getElementById('status').innerText =
        'Нет сети — показываются сохранённые тайлы';
});

updateOfflineStatus();
setTimeout(loadRoadDirections, 900);

// Скрываем все плавающие элементы, кроме спидометра и кнопки
// возврата к текущему местоположению. Любое касание возвращает интерфейс.
let controlsIdleTimer = null;

function revealControls() {
    document.body.classList.remove('controls-hidden');
    clearTimeout(controlsIdleTimer);
    controlsIdleTimer = setTimeout(() => {
        document.body.classList.add('controls-hidden');
    }, 4000);
}

['pointerdown', 'pointermove', 'touchstart', 'click', 'keydown', 'wheel']
    .forEach(eventName => {
        document.addEventListener(eventName, revealControls, {
            passive: true,
            capture: true
        });
    });

revealControls();

function updateLocation(lat, lon, speed, accuracy) {

    userPosition = [lat, lon];

    if (!userMarker) {

        userMarker = L.circleMarker(
            userPosition,
            {
                radius: 8,
                color: '#ffffff',
                weight: 3,
                fillColor: '#1976d2',
                fillOpacity: 1
            }
        ).addTo(map);

    } else {

        userMarker.setLatLng(userPosition);
    }

    if (accuracyCircle) {
        map.removeLayer(accuracyCircle);
    }

    accuracyCircle = L.circle(
        userPosition,
        {
            radius: accuracy,
            color: '#1976d2',
            fillColor: '#1976d2',
            fillOpacity: 0.10,
            weight: 1
        }
    ).addTo(map);

    let shownSpeed = speed < 3 ? 0 : speed;

    document.getElementById('speed').innerHTML =
        Math.round(shownSpeed) + ' <small>км/ч</small>';

    document.getElementById('status').innerText =
        'GPS: ' + Math.round(accuracy) + ' м';

    if (followingUser) {\n        mapLibre.easeTo({center:[lon,lat], zoom:Math.max(mapLibre.getZoom(),16), pitch:document.body.classList.contains('car-mode')?60:48, duration:650});\n    }\n\n    if (!cityLookupAttempted) {
        cityLookupAttempted = true;
        detectCity(lat, lon);
    }
}

function centerOnUser() {

    if (!userPosition) {
        document.getElementById('status').innerText =
            'Ожидание GPS...';
        return;
    }

    followingUser = true;\n    mapLibre.easeTo({center:[userPosition[1],userPosition[0]],zoom:16,pitch:document.body.classList.contains('car-mode')?60:48,duration:500});
}

async function detectCity(lat, lon) {

    try {

        const response = await fetch(
            'https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat='
            + lat + '&lon=' + lon
            + '&zoom=10&addressdetails=1'
        );

        const data = await response.json();

        const address = data.address || {};

        currentCity =
            address.city ||
            address.town ||
            address.village ||
            address.county ||
            "";

        currentCountry = address.country || "";

        if (currentCity) {

            document.getElementById('status').innerText =
                'Город: ' + currentCity;

        }

    } catch (error) {

        console.log('City detection error:', error);

    }
}

async function geocode(query) {

    let fullQuery = query;

    if (currentCity && !query.includes(currentCity)) {
        fullQuery += ', ' + currentCity;
    }

    if (
        currentCountry &&
        !fullQuery.includes(currentCountry)
    ) {
        fullQuery += ', ' + currentCountry;
    }

    const url =
        'https://nominatim.openstreetmap.org/search?format=jsonv2&limit=5&q='
        + encodeURIComponent(fullQuery);

    const response = await fetch(url);

    return await response.json();
}

const RECENT_KEY = 'openmapapp_recent_v1';
const FAVORITES_KEY = 'openmapapp_favorites_v1';

function readStored(key) {
    try { return JSON.parse(localStorage.getItem(key) || '[]'); }
    catch (_) { return []; }
}

function saveRecent(value) {
    const items = [value, ...readStored(RECENT_KEY).filter(x => x !== value)].slice(0, 8);
    localStorage.setItem(RECENT_KEY, JSON.stringify(items));
}

function saveFavorite() {
    const input = document.getElementById('destination');
    const value = input.value.trim() || document.getElementById('search').value.trim();
    if (!value) { alert('Сначала введи название места или адрес'); return; }
    const items = readStored(FAVORITES_KEY);
    if (items.some(x => x.toLowerCase() === value.toLowerCase())) { alert('Это место уже сохранено'); return; }
    items.unshift(value);
    localStorage.setItem(FAVORITES_KEY, JSON.stringify(items.slice(0, 20)));
    renderPlaces();
    document.getElementById('placesPanel').style.display = 'block';
}

function togglePlaces() {
    const panel = document.getElementById('placesPanel');
    panel.style.display = panel.style.display === 'none' ? 'block' : 'none';
    if (panel.style.display === 'block') renderPlaces();
}

function renderPlaces() {
    const panel = document.getElementById('placesPanel');
    const favorites = readStored(FAVORITES_KEY);
    const recent = readStored(RECENT_KEY);
    panel.innerHTML = '<b>★ Избранное</b>' + (favorites.length ? '' : '<p>Пока нет сохранённых мест</p>');
    favorites.forEach((name, index) => {
        const row = document.createElement('div'); row.className = 'place-row';
        const open = document.createElement('button'); open.textContent = name; open.onclick = () => { document.getElementById('destination').value = name; panel.style.display = 'none'; buildRoute(); };
        const remove = document.createElement('button'); remove.className = 'remove-place'; remove.textContent = '×'; remove.title = 'Удалить'; remove.onclick = () => { const list = readStored(FAVORITES_KEY); list.splice(index,1); localStorage.setItem(FAVORITES_KEY,JSON.stringify(list)); renderPlaces(); };
        row.append(open, remove); panel.append(row);
    });
    const heading = document.createElement('p'); heading.innerHTML = '<b>Недавние поиски</b>'; panel.append(heading);
    recent.forEach(name => { const row=document.createElement('div'); row.className='place-row'; const btn=document.createElement('button'); btn.textContent='↻ '+name; btn.onclick=()=>{document.getElementById('search').value=name; panel.style.display='none'; searchPlaces();}; row.append(btn); panel.append(row); });
}

function quickPlace(kind) {
    const key = 'openmapapp_' + kind + '_v1';
    const current = localStorage.getItem(key);
    if (current) {
        document.getElementById('destination').value = current;
        buildRoute();
        return;
    }
    const value = prompt(kind === 'home' ? 'Введи адрес дома:' : 'Введи адрес работы:');
    if (value && value.trim()) {
        localStorage.setItem(key, value.trim());
        document.getElementById('destination').value = value.trim();
        buildRoute();
    }
}

function toggleCarMode() {
    document.body.classList.toggle('car-mode');
    localStorage.setItem('openmapapp_car_mode', document.body.classList.contains('car-mode') ? '1' : '0');
    revealControls();
}
function toggleNight() {
    document.body.classList.toggle('night');
    localStorage.setItem('openmapapp_night', document.body.classList.contains('night') ? '1' : '0');
    revealControls();
}
function showCompass(degrees) {
    deviceHeading = degrees;
    const el = document.getElementById('compass');
    el.style.transform = 'rotate(' + (-degrees) + 'deg)';
}
window.addEventListener('deviceorientation', event => {
    if (event.webkitCompassHeading != null) showCompass(event.webkitCompassHeading);
    else if (event.alpha != null) showCompass(360 - event.alpha);
});
async function findNearby() {
    if (!userPosition) { document.getElementById('status').innerText = 'Ожидание GPS для поиска рядом'; return; }
    const [lat, lon] = userPosition;
    const south = lat - 0.025, north = lat + 0.025, west = lon - 0.035, east = lon + 0.035;
    const query = '[out:json][timeout:15];(node["amenity"~"fuel|parking|car_repair"](' + south + ',' + west + ',' + north + ',' + east + ');way["amenity"~"fuel|parking|car_repair"](' + south + ',' + west + ',' + north + ',' + east + '););out center 60;';
    const panel = document.getElementById('poiPanel');
    panel.style.display = 'block'; panel.textContent = 'Ищем АЗС, парковки и автосервисы…';
    try {
        const response = await fetch('https://overpass-api.de/api/interpreter', {method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'data='+encodeURIComponent(query)});
        if (!response.ok) throw new Error('Overpass');
        const data = await response.json(); poiLayer.clearLayers();
        const labels = [];
        (data.elements || []).forEach(item => {
            const p = item.lat != null ? [item.lat,item.lon] : item.center ? [item.center.lat,item.center.lon] : null;
            if (!p) return;
            const type = (item.tags || {}).amenity;
            const label = type === 'fuel' ? '⛽ АЗС' : type === 'parking' ? '🅿 Парковка' : '🔧 Автосервис';
            const name = (item.tags || {}).name || label;
            L.marker(p).addTo(poiLayer).bindPopup(name + ' · ' + label);
            labels.push(name + ' — ' + label);
        });
        panel.textContent = labels.length ? labels.slice(0,25).join(' · ') : 'Рядом ничего не найдено в данных OpenStreetMap';
    } catch (_) { panel.textContent = 'Не удалось загрузить места. Проверь подключение к интернету.'; }
    revealControls();
}

function clearRoute() {
    if (routeLayer) { map.removeLayer(routeLayer); routeLayer = null; }
    document.getElementById('routeInfo').style.display='none';
    document.getElementById('destination').value='';
    document.getElementById('status').innerText='Маршрут сброшен';
}

async function searchPlaces() {

    const query =
        document.getElementById('search').value.trim();

    if (!query) return;

    try {

        const results = await geocode(query);
        saveRecent(query);

        if (!results.length) {

            document.getElementById('status').innerText =
                'Ничего не найдено';

            return;
        }

        const place = results[0];

        const position = [
            parseFloat(place.lat),
            parseFloat(place.lon)
        ];

        map.setView(position, 16);

        L.marker(position)
            .addTo(map)
            .bindPopup(place.display_name)
            .openPopup();

        document.getElementById('status').innerText =
            'Найдено: ' + place.name;

    } catch (error) {

        document.getElementById('status').innerText =
            'Ошибка поиска';

    }
}

async function buildRoute() {

    const destination =
        document.getElementById('destination').value.trim();

    if (!destination) return;

    if (!userPosition) {

        document.getElementById('routeInfo').style.display = 'block';
        document.getElementById('routeInfo').innerText =
            'Ожидание GPS...';

        return;
    }

    try {

        document.getElementById('routeInfo').style.display = 'block';
        document.getElementById('routeInfo').innerText =
            'Построение маршрута...';

        const results = await geocode(destination);
        saveRecent(destination);

        if (!results.length) {

            document.getElementById('routeInfo').innerText =
                'Место не найдено';

            return;
        }

        const place = results[0];

        const destLat = parseFloat(place.lat);
        const destLon = parseFloat(place.lon);

        await requestRoute(destLat, destLon);

    } catch (error) {

        document.getElementById('routeInfo').innerText =
            'Ошибка построения маршрута';

    }
}

async function requestRoute(destLat, destLon) {

    const start = userPosition;

    const url =
        'https://router.project-osrm.org/route/v1/driving/'
        + start[1] + ',' + start[0] + ';'
        + destLon + ',' + destLat
        + '?overview=full&geometries=geojson&alternatives=true&steps=false';

    const response = await fetch(url);

    const data = await response.json();

    if (
        data.code !== 'Ok' ||
        !data.routes ||
        !data.routes.length
    ) {

        document.getElementById('routeInfo').innerText =
            'Маршрут не найден';

        return;
    }

    const route = data.routes[0];

    availableRoutes = data.routes;
    selectedRouteIndex = 0;
    drawSelectedRoute();
    const alt = document.getElementById('alternatives');
    if (alt) alt.remove();
    const info = document.getElementById('routeInfo');
    const chooser = document.createElement('div'); chooser.id = 'alternatives';
    if (availableRoutes.length > 1) {
        availableRoutes.forEach((option, index) => {
            const button = document.createElement('button');
            button.textContent = 'Вариант ' + (index + 1) + ' · ' + (option.distance/1000).toFixed(1) + ' км';
            button.onclick = () => { selectedRouteIndex = index; drawSelectedRoute(); updateRouteSummary(); };
            chooser.append(button);
        });
        info.append(chooser);
    }
    map.fitBounds(routeLayer.getBounds());

    updateRouteSummary();
}

function drawSelectedRoute() {
    const route = availableRoutes[selectedRouteIndex];
    if (!route) return;
    if (routeLayer) map.removeLayer(routeLayer);
    routeLayer = L.geoJSON(route.geometry, {style:{color:'#1976d2',weight:6}}).addTo(map);
}
function updateRouteSummary() {
    const route = availableRoutes[selectedRouteIndex];
    if (!route) return;
    const distance = (route.distance/1000).toFixed(1);
    const duration = Math.round(route.duration/60);
    const info = document.getElementById('routeInfo');
    const chooser = document.getElementById('alternatives');
    info.style.display = 'block';
    info.firstChild && info.firstChild.nodeType === 3 ? info.firstChild.textContent = '' : null;
    const summary = 'Маршрут ' + (selectedRouteIndex+1) + ': ' + distance + ' км · В пути: ' + duration + ' мин';
    let textNode = info.querySelector('.route-summary');
    if (!textNode) { textNode = document.createElement('div'); textNode.className='route-summary'; info.prepend(textNode); }
    textNode.textContent = summary;
    if (chooser && chooser.parentNode === info) info.append(chooser);
}

// Обработка запросов от других приложений Android.
async function openExternalDestination(destination) {

    document.getElementById('destination').value =
        destination;

    const parts = destination.split(',');

    if (
        parts.length === 2 &&
        !isNaN(parseFloat(parts[0])) &&
        !isNaN(parseFloat(parts[1]))
    ) {

        const lat = parseFloat(parts[0]);
        const lon = parseFloat(parts[1]);

        if (userPosition) {
            await requestRoute(lat, lon);
        } else {

            map.setView([lat, lon], 16);

            L.marker([lat, lon])
                .addTo(map)
                .bindPopup('Место назначения')
                .openPopup();

        }

    } else {

        await buildRoute();

    }
}

document.getElementById('status').innerText = 'Загрузка векторной карты…';
if (localStorage.getItem('openmapapp_night') === '1') document.body.classList.add('night');
if (localStorage.getItem('openmapapp_car_mode') === '1') document.body.classList.add('car-mode');
renderPlaces();

</script>

</body>
</html>
    """.trimIndent()
}
