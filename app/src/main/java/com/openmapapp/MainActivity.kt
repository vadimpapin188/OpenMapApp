
package com.openmapapp

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import android.widget.Toast

class MainActivity : Activity(), LocationListener {

    private lateinit var webView: WebView
    private lateinit var locationManager: LocationManager

    private var lastLocation: Location? = null
    private var mapReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        locationManager =
            getSystemService(LOCATION_SERVICE) as LocationManager

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                mapReady = true
                lastLocation?.let { sendLocation(it) }
            }
        }

        webView.addJavascriptInterface(this, "Android")

        webView.loadDataWithBaseURL(
            "https://www.openstreetmap.org/",
            """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="viewport"
                    content="width=device-width, initial-scale=1.0">

                <link rel="stylesheet"
                    href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">

                <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>

                <style>
                    * {
                        box-sizing: border-box;
                    }

                    html, body, #map {
                        width: 100%;
                        height: 100%;
                        margin: 0;
                        padding: 0;
                        font-family: Arial;
                    }

                    #panel {
                        position: absolute;
                        z-index: 1000;
                        top: 10px;
                        left: 10px;
                        right: 10px;
                        background: white;
                        padding: 12px;
                        border-radius: 15px;
                        box-shadow: 0 2px 12px #0004;
                    }

                    input {
                        width: 100%;
                        padding: 12px;
                        margin-bottom: 7px;
                        border: 1px solid #ddd;
                        border-radius: 9px;
                        font-size: 15px;
                    }

                    button {
                        border: none;
                        border-radius: 9px;
                        padding: 11px;
                        font-size: 14px;
                        cursor: pointer;
                    }

                    .primary {
                        width: 100%;
                        background: #1685ff;
                        color: white;
                        font-weight: bold;
                    }

                    .secondary {
                        width: 100%;
                        background: #edf3fa;
                        color: #222;
                        margin-bottom: 7px;
                    }

                    #results {
                        max-height: 160px;
                        overflow-y: auto;
                    }

                    .result {
                        display: block;
                        width: 100%;
                        text-align: left;
                        background: white;
                        border-top: 1px solid #eee;
                        border-radius: 0;
                        padding: 10px 4px;
                    }

                    #speed {
                        position: absolute;
                        z-index: 1000;
                        bottom: 20px;
                        left: 12px;
                        background: white;
                        padding: 10px 16px;
                        border-radius: 13px;
                        box-shadow: 0 2px 10px #0004;
                    }

                    #speedValue {
                        font-size: 25px;
                        font-weight: bold;
                    }

                    #locate {
                        position: absolute;
                        z-index: 1000;
                        right: 15px;
                        bottom: 20px;
                        width: 48px;
                        height: 48px;
                        border-radius: 50%;
                        background: white;
                        font-size: 23px;
                        box-shadow: 0 2px 10px #0004;
                    }

                    #routeInfo {
                        font-size: 13px;
                        color: #333;
                        margin-top: 8px;
                    }

                    @media (orientation: landscape), (min-width: 700px) {

                        #panel {
                            top: 10px;
                            right: 10px;
                            left: auto;
                            width: 280px;
                            max-width: calc(100vw - 20px);
                            padding: 10px;
                            border-radius: 13px;
                        }

                        #panel input {
                            padding: 9px;
                            font-size: 13px;
                            margin-bottom: 5px;
                        }

                        #panel button {
                            padding: 9px;
                            font-size: 13px;
                        }

                        #results {
                            max-height: 100px;
                            overflow-y: auto;
                        }

                        #speed {
                            top: 230px;
                            bottom: auto;
                            right: 10px;
                            left: auto;
                            padding: 9px 14px;
                            border-radius: 12px;
                        }

                        #speedValue {
                            font-size: 23px;
                        }

                        #locate {
                            right: 15px;
                            bottom: 15px;
                        }
                    }
                </style>
            </head>

            <body>

                <div id="map"></div>

                <div id="panel">

                    <input
                        id="from"
                        placeholder="Откуда? (пусто = моё местоположение)">

                    <input
                        id="to"
                        placeholder="Куда? Введите адрес или место">

                    <button class="secondary" onclick="searchPlaces()">
                        🔎 Найти место
                    </button>

                    <div id="results"></div>

                    <button class="primary" onclick="buildRoute()">
                        Построить маршрут
                    </button>

                    <div id="routeInfo"></div>

                </div>

                <div id="speed">
                    <div style="font-size:12px;color:#666">
                        СКОРОСТЬ
                    </div>
                    <span id="speedValue">0</span>
                    <span>км/ч</span>
                </div>

                <button id="locate" onclick="centerOnUser()">
                    ◎
                </button>

                <script>

                    const map = L.map('map').setView(
                        [52.2871, 76.9674], 13
                    );

                    L.tileLayer(
                        'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
                        {
                            maxZoom: 19,
                            attribution: '&copy; OpenStreetMap contributors'
                        }
                    ).addTo(map);

                    let userMarker = null;
                    let accuracyCircle = null;
                    let destinationMarker = null;
                    let routeLayer = null;

                    let currentLat = null;
                    let currentLon = null;

                    let currentCity = null;
                    let currentCountry = null;
                    let cityLookupInProgress = false;
                    let cityLookupAttempted = false;

                    function updateLocation(lat, lon, accuracy, speed) {

                        currentLat = lat;
                        currentLon = lon;

                        if (!currentCity && !cityLookupAttempted) {
                            detectCity(lat, lon);
                        }

                        const position = [lat, lon];

                        if (!userMarker) {
                            userMarker = L.circleMarker(position, {
                                radius: 9,
                                color: '#ffffff',
                                weight: 3,
                                fillColor: '#1685ff',
                                fillOpacity: 1
                            }).addTo(map);

                            map.setView(position, 16);

                        } else {
                            userMarker.setLatLng(position);
                        }

                        if (accuracyCircle) {
                            map.removeLayer(accuracyCircle);
                        }

                        accuracyCircle = L.circle(position, {
                            radius: accuracy,
                            color: '#1685ff',
                            fillColor: '#1685ff',
                            fillOpacity: 0.10,
                            weight: 1
                        }).addTo(map);

                        document.getElementById('speedValue').textContent =
                            (speed < 3 ? 0 : speed).toFixed(0);
                    }

                    function centerOnUser() {
                        if (currentLat !== null) {
                            map.setView(
                                [currentLat, currentLon], 17
                            );
                        }
                    }

                    async function detectCity(lat, lon) {

                        if (cityLookupInProgress || cityLookupAttempted) {
                            return;
                        }

                        cityLookupInProgress = true;
                        cityLookupAttempted = true;

                        try {
                            const url =
                                'https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat='
                                + lat + '&lon=' + lon
                                + '&zoom=10&addressdetails=1';

                            const response = await fetch(url);

                            if (!response.ok) {
                                throw new Error('Ошибка определения города');
                            }

                            const data = await response.json();
                            const address = data.address || {};

                            currentCity =
                                address.city ||
                                address.town ||
                                address.village ||
                                address.municipality ||
                                address.county ||
                                null;

                            currentCountry = address.country || null;

                            if (currentCity) {
                                document.getElementById('routeInfo').textContent =
                                    'Город поиска: ' + currentCity;
                            } else {
                                document.getElementById('routeInfo').textContent =
                                    'Не удалось определить город';
                            }

                        } catch (error) {
                            console.log('Ошибка определения города:', error);

                            document.getElementById('routeInfo').textContent =
                                'Не удалось определить город. Перезапустите приложение.';
                        } finally {
                            cityLookupInProgress = false;
                        }
                    }

                    async function geocode(query) {

                        if (!currentCity) {
                            throw new Error('Город ещё не определён');
                        }

                        const fullQuery =
                            query + ', ' + currentCity +
                            (currentCountry ? ', ' + currentCountry : '');

                        const url =
                            'https://nominatim.openstreetmap.org/search?format=jsonv2&limit=5&q='
                            + encodeURIComponent(fullQuery);

                        const response = await fetch(url);

                        if (!response.ok) {
                            throw new Error('Ошибка поиска');
                        }

                        return await response.json();
                    }

                    async function searchPlaces() {

                        const query =
                            document.getElementById('to').value.trim();

                        if (!query) {
                            alert('Введите название места или адрес');
                            return;
                        }

                        const resultsBox =
                            document.getElementById('results');

                        if (!currentCity) {
                            resultsBox.textContent =
                                'Определяем город по GPS. Подождите немного...';
                            return;
                        }

                        resultsBox.textContent = 'Ищем в городе ' +
                            currentCity + '...';

                        try {
                            const results = await geocode(query);

                            resultsBox.replaceChildren();

                            if (results.length === 0) {
                                resultsBox.textContent =
                                    'В этом городе ничего не найдено';
                                return;
                            }

                            results.forEach(place => {

                                const button =
                                    document.createElement('button');

                                button.className = 'result';
                                button.textContent = place.display_name;

                                button.onclick = () => {
                                    selectPlace(place);
                                };

                                resultsBox.appendChild(button);
                            });

                        } catch (error) {
                            resultsBox.textContent =
                                'Ошибка поиска. Проверьте интернет.';
                        }
                    }

                    function selectPlace(place) {

                        const lat = Number(place.lat);
                        const lon = Number(place.lon);

                        document.getElementById('to').value =
                            place.display_name;

                        document.getElementById('results').replaceChildren();

                        if (destinationMarker) {
                            map.removeLayer(destinationMarker);
                        }

                        destinationMarker = L.marker([lat, lon])
                            .addTo(map)
                            .bindPopup(place.display_name)
                            .openPopup();

                        map.setView([lat, lon], 16);
                    }

                    async function buildRoute() {

                        const fromText =
                            document.getElementById('from').value.trim();

                        const toText =
                            document.getElementById('to').value.trim();

                        const info =
                            document.getElementById('routeInfo');

                        if (!toText) {
                            alert('Введите пункт назначения');
                            return;
                        }

                        if (!currentCity) {
                            info.textContent =
                                'Сначала дождитесь определения города';
                            return;
                        }

                        info.textContent = 'Строим маршрут...';

                        try {

                            let startLat;
                            let startLon;

                            if (fromText === '') {

                                if (currentLat === null) {
                                    info.textContent =
                                        'Ожидаем определение местоположения';
                                    return;
                                }

                                startLat = currentLat;
                                startLon = currentLon;

                            } else {

                                const startResults =
                                    await geocode(fromText);

                                if (startResults.length === 0) {
                                    info.textContent =
                                        'Начальная точка не найдена в этом городе';
                                    return;
                                }

                                startLat = Number(startResults[0].lat);
                                startLon = Number(startResults[0].lon);
                            }

                            const endResults = await geocode(toText);

                            if (endResults.length === 0) {
                                info.textContent =
                                    'Место назначения не найдено в этом городе';
                                return;
                            }

                            const endLat = Number(endResults[0].lat);
                            const endLon = Number(endResults[0].lon);

                            const url =
                                'https://router.project-osrm.org/route/v1/driving/'
                                + startLon + ',' + startLat + ';'
                                + endLon + ',' + endLat
                                + '?overview=full&geometries=geojson';

                            const response = await fetch(url);

                            if (!response.ok) {
                                throw new Error('Ошибка маршрутизации');
                            }

                            const data = await response.json();

                            if (data.code !== 'Ok' ||
                                !data.routes ||
                                data.routes.length === 0) {

                                info.textContent = 'Маршрут не найден';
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
                                        color: '#1685ff',
                                        weight: 6,
                                        opacity: 0.85
                                    }
                                }
                            ).addTo(map);

                            map.fitBounds(routeLayer.getBounds(), {
                                padding: [35, 35]
                            });

                            const km =
                                (route.distance / 1000).toFixed(1);

                            const minutes =
                                Math.round(route.duration / 60);

                            info.textContent =
                                'Маршрут: ' + km +
                                ' км · Примерно ' + minutes + ' мин.';

                        } catch (error) {

                            info.textContent =
                                'Не удалось построить маршрут. Проверьте интернет.';
                        }
                    }

                    window.updateLocation = updateLocation;
                    window.centerOnUser = centerOnUser;

                </script>

            </body>
            </html>
            """.trimIndent(),
            "text/html",
            "UTF-8",
            null
        )

        setContentView(webView)
    }

    @JavascriptInterface
    fun centerLocation() {
        runOnUiThread {
            webView.evaluateJavascript("centerOnUser()", null)
        }
    }

    private fun requestLocation() {

        val fineGranted = checkSelfPermission(
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseGranted = checkSelfPermission(
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineGranted && !coarseGranted) {

            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                100
            )

            return
        }

        try {

            val provider = if (fineGranted) {
                LocationManager.GPS_PROVIDER
            } else {
                LocationManager.NETWORK_PROVIDER
            }

            locationManager.requestLocationUpdates(
                provider,
                1000L,
                1f,
                this
            )

        } catch (e: Exception) {

            Toast.makeText(
                this,
                "Не удалось запустить определение местоположения",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun sendLocation(location: Location) {

        if (!mapReady) return

        val speed = if (location.hasSpeed()) {
            location.speed * 3.6f
        } else {
            0f
        }

        webView.evaluateJavascript(
            "updateLocation(${location.latitude}, " +
            "${location.longitude}, " +
            "${location.accuracy}, $speed)",
            null
        )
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

        if (requestCode == 100 &&
            grantResults.isNotEmpty() &&
            grantResults.any {
                it == PackageManager.PERMISSION_GRANTED
            }
        ) {
            requestLocation()
        }
    }

    override fun onLocationChanged(location: Location) {

        lastLocation = location

        runOnUiThread {
            sendLocation(location)
        }
    }

    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

    @Suppress("DEPRECATION")
    override fun onStatusChanged(
        provider: String?,
        status: Int,
        extras: Bundle?
    ) {}

    override fun onResume() {
        super.onResume()
        requestLocation()
    }

    override fun onPause() {
        super.onPause()
        locationManager.removeUpdates(this)
    }
}
