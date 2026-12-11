package com.djt.jukeanator_engine.web.getapp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GetAppControllerTest {

  private static final String IPHONE =
      "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148";
  private static final String IPAD =
      "Mozilla/5.0 (iPad; CPU OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148";
  private static final String ANDROID =
      "Mozilla/5.0 (Linux; Android 15; SM-S926U) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36";
  private static final String DESKTOP =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36";
  private static final String CRAWLER =
      "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)";

  private static final String IOS_LISTING = "https://apps.apple.com/us/app/jukeanator/id1234567890";
  private static final String ANDROID_LISTING =
      "https://play.google.com/store/apps/details?id=com.jukeanator.app";

  private static GetAppController controller(String iosStoreUrl, String androidStoreUrl) {
    MobileAppProperties properties = new MobileAppProperties();
    properties.setIosStoreUrl(iosStoreUrl);
    properties.setAndroidStoreUrl(androidStoreUrl);
    return new GetAppController(properties);
  }

  @Test
  void unpublishedAppsSendPhonesToTheStoreHomePages() {
    GetAppController controller = controller(null, "  ");
    assertEquals(GetAppController.APP_STORE_HOME_URL, controller.destinationFor(IPHONE));
    assertEquals(GetAppController.APP_STORE_HOME_URL, controller.destinationFor(IPAD));
    assertEquals(GetAppController.GOOGLE_PLAY_HOME_URL, controller.destinationFor(ANDROID));
  }

  @Test
  void publishedAppsSendPhonesToTheirListings() {
    GetAppController controller = controller(" " + IOS_LISTING + " ", ANDROID_LISTING);
    assertEquals(IOS_LISTING, controller.destinationFor(IPHONE));
    assertEquals(IOS_LISTING, controller.destinationFor(IPAD));
    assertEquals(ANDROID_LISTING, controller.destinationFor(ANDROID));
  }

  @Test
  void everyoneElseGoesToTheHomePageNeverTheWebUi() {
    for (GetAppController controller : new GetAppController[] {controller(null, null),
        controller(IOS_LISTING, ANDROID_LISTING)}) {
      assertEquals("/", controller.destinationFor(DESKTOP));
      assertEquals("/", controller.destinationFor(CRAWLER));
      assertEquals("/", controller.destinationFor(null));
      assertEquals("/", controller.destinationFor(""));
    }
  }
}
