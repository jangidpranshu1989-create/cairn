package app.kairo.shots

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.kairo.ui.gallery.DesignGallery
import org.junit.Rule
import org.junit.Test

class GalleryShots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false), maxPercentDifference = 1.0)

    @Test fun galleryLight1() = paparazzi.snapshot { DesignGallery(initialDark = false) }
    @Test fun galleryLight2() = paparazzi.snapshot { DesignGallery(initialDark = false, initialScroll = 2300) }
    @Test fun galleryDark1() = paparazzi.snapshot { DesignGallery(initialDark = true) }
    @Test fun galleryDark2() = paparazzi.snapshot { DesignGallery(initialDark = true, initialScroll = 2300) }
}
