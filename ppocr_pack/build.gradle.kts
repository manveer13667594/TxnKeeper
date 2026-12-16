// Play Asset Delivery: the PaddleOCR models (about 31 MB) are not in the app. Google Play keeps them
// and the app downloads them when "Better accuracy" is first used ("on-demand" delivery).
plugins {
    id("com.android.asset-pack")
}

assetPack {
    packName.set("ppocr_pack")   // the name the app asks Play for (see PaddleModels.PACK)
    dynamicDelivery {
        deliveryType.set("on-demand")
    }
}
