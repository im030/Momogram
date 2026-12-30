@Override
public void readParams(InputSerializedData stream, boolean exception) {
    readParamsScheme(stream, exception);
    // nekox: Fix crash when open invalid location
    if (lat < moe.hx030.momogram.maplibre.GeoUtils.MIN_LATITUDE) {
        lat = moe.hx030.momogram.maplibre.GeoUtils.MIN_LATITUDE;
    } else if (lat > moe.hx030.momogram.maplibre.GeoUtils.MAX_LATITUDE) {
        lat = moe.hx030.momogram.maplibre.GeoUtils.MAX_LATITUDE;
    }
    if (_long < moe.hx030.momogram.maplibre.GeoUtils.MIN_LONGITUDE) {
        _long = moe.hx030.momogram.maplibre.GeoUtils.MIN_LONGITUDE;
    } else if (_long > moe.hx030.momogram.maplibre.GeoUtils.MAX_LONGITUDE) {
        _long = moe.hx030.momogram.maplibre.GeoUtils.MAX_LONGITUDE;
    }
}