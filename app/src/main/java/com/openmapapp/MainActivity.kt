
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
        webView.webViewClient = WebViewClient()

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
                    html, body, #map {
                        width: 100%;
                        height: 100%;
                        margin: 0;
                        padding: 0;
                    }

                    #speed {
                        position: absolute;
                        z-index: 1000;
                        bottom: 25px;
                        left: 15px;
                        background: white;
                        padding: 12px 18px;
                        border-radius: 14px;
                        font-family: Arial;
                        box-shadow: 0 2px 10px #0004;
                    }

                    #speedValue {
                        font-size: 28px;
                        font-weight: bold;
                    }

                    #locate {
                        position: absolute;
                        z-index: 1000;
                        right: 15px;
                        bottom: 25px;
                        width: 50px;
                        height: 50px;
                        border: none;
                        border-radius: 50%;
                        background: white;
                        font-size: 24px;
                        box-shadow: 0 2px 10px #0004;
                    }
                </style>
            </head>

            <body>

                <div id="map"></div>

                <div id="speed">
                    <div style="font-size:12px;color:#666">
                        СКОРОСТЬ
                    </div>
                    <span id="speedValue">0</span>
                    <span>км/ч</span>
                </div>

                <button id="locate"
                    onclick="Android.centerLocation()">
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
                    let currentLat = null;
                    let currentLon = null;

                    function updateLocation(lat, lon, accuracy, speed) {
                        currentLat = lat;
                        currentLon = lon;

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
                            speed.toFixed(0);
                    }

                    function centerOnUser() {
                        if (currentLat !== null) {
                            map.setView(
                                [currentLat, currentLon], 17
                            );
                        }
                    }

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

        val speed = if (location.hasSpeed()) {
            location.speed * 3.6f
        } else {
            0f
        }

        val lat = location.latitude
        val lon = location.longitude
        val accuracy = location.accuracy.toDouble()

        runOnUiThread {
            webView.evaluateJavascript(
                "updateLocation($lat, $lon, $accuracy, $speed)",
                null
            )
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
