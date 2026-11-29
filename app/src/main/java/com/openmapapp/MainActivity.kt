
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

<link rel="stylesheet"
href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>

<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js">
</script>

<style>

* {
    box-sizing: border-box;
}

html, body {
    margin: 0;
    padding: 0;
    width: 100%;
    height: 100%;
    font-family: Arial, sans-serif;
}

#map {
    width: 100%;
    height: 100%;
}

.panel {
    position: absolute;
    z-index: 1000;
    top: 10px;
    left: 10px;
    width: 280px;
    max-width: calc(100% - 20px);
    padding: 12px;
    border-radius: 12px;
    background: white;
    box-shadow: 0 2px 10px #0003;
    transition: transform 0.45s ease, opacity 0.45s ease;
    will-change: transform;
}

.panel.hidden {
    transform: translateX(calc(100% + 24px));
    opacity: 0;
    pointer-events: none;
}

.logo {
    font-size: 20px;
    font-weight: bold;
    margin-bottom: 10px;
}

input {
    width: 100%;
    padding: 10px;
    margin-bottom: 7px;
    border: 1px solid #ccc;
    border-radius: 7px;
    font-size: 14px;
}

button {
    padding: 10px;
    border: none;
    border-radius: 7px;
    background: #1976d2;
    color: white;
    font-size: 14px;
    cursor: pointer;
}

.buttons {
    display: flex;
    gap: 6px;
}

.buttons button {
    flex: 1;
}

#status {
    font-size: 12px;
    color: #555;
    margin-top: 8px;
}

#speed {
    position: absolute;
    z-index: 1000;
    right: 12px;
    top: 12px;
    padding: 10px 14px;
    border-radius: 10px;
    background: white;
    box-shadow: 0 2px 10px #0003;
    font-size: 22px;
    font-weight: bold;
    transition: top 0.45s ease, right 0.45s ease, transform 0.45s ease, font-size 0.45s ease, padding 0.45s ease;
}

#speed.compact {
    top: 12px !important;
    right: 12px;
    padding: 6px 9px;
    font-size: 15px;
}

#speed small {
    font-size: 11px;
    font-weight: normal;
}

#locate {
    position: absolute;
    z-index: 1000;
    right: 15px;
    bottom: 25px;
    width: 48px;
    height: 48px;
    border-radius: 50%;
    font-size: 22px;
}

#routeInfo {
    font-size: 12px;
    margin-top: 7px;
}

@media (orientation: landscape), (min-width: 700px) {

    .panel {
        top: 12px;
        right: 12px;
        left: auto;
        width: 280px;
    }

    #speed {
        top: 230px;
        right: 12px;
    }
}

</style>
</head>

<body>

<div id="map"></div>

<div class="panel">

    <div class="logo">OpenMapApp</div>

    <input
        id="search"
        placeholder="Поиск места..."
    >

    <button onclick="searchPlaces()" style="width:100%">
        Найти
    </button>

    <hr>

    <input
        id="destination"
        placeholder="Куда построить маршрут?"
    >

    <button onclick="buildRoute()" style="width:100%">
        Построить маршрут
    </button>

    <div id="status">
        Загрузка карты...
    </div>

    <div id="routeInfo"></div>

</div>

<div id="speed">
    0 <small>км/ч</small>
</div>

<button id="locate" onclick="centerOnUser()">◎</button>

<script>

const map = L.map('map').setView(
    [52.2871, 76.9674],
    13
);

L.tileLayer(
    'https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',
    {
        maxZoom: 19,
        attribution: '© OpenStreetMap contributors'
    }
).addTo(map);

let userMarker = null;
let accuracyCircle = null;
let routeLayer = null;

let userPosition = null;
let currentCity = "";
let currentCountry = "";
let cityLookupAttempted = false;

// Автоматически прячем панель после 5 секунд бездействия.
let inactivityTimer = null;

function showControls() {
    document.querySelector('.panel').classList.remove('hidden');
    document.getElementById('speed').classList.remove('compact');

    clearTimeout(inactivityTimer);
    inactivityTimer = setTimeout(() => {
        document.querySelector('.panel').classList.add('hidden');
        document.getElementById('speed').classList.add('compact');
    }, 5000);
}

document.addEventListener('pointerdown', showControls, true);
document.addEventListener('keydown', showControls, true);
document.addEventListener('wheel', showControls, { passive: true });
document.addEventListener('touchmove', showControls, { passive: true });
showControls();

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

    if (!cityLookupAttempted) {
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

    map.setView(userPosition, 16);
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

async function searchPlaces() {

    const query =
        document.getElementById('search').value.trim();

    if (!query) return;

    try {

        const results = await geocode(query);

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

        document.getElementById('routeInfo').innerText =
            'Ожидание GPS...';

        return;
    }

    try {

        document.getElementById('routeInfo').innerText =
            'Построение маршрута...';

        const results = await geocode(destination);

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
        + '?overview=full&geometries=geojson';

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

    if (routeLayer) {
        map.removeLayer(routeLayer);
    }

    routeLayer = L.geoJSON(
        route.geometry,
        {
            style: {
                color: '#1976d2',
                weight: 6
            }
        }
    ).addTo(map);

    map.fitBounds(routeLayer.getBounds());

    const distance =
        (route.distance / 1000).toFixed(1);

    const duration =
        Math.round(route.duration / 60);

    document.getElementById('routeInfo').innerText =
        'Расстояние: ' + distance
        + ' км · Время: ' + duration + ' мин';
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

document.getElementById('status').innerText =
    'Карта загружена';

</script>

</body>
</html>
    """.trimIndent()
}
