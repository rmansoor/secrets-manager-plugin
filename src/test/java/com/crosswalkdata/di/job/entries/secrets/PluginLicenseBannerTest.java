package com.crosswalkdata.di.job.entries.secrets;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.pentaho.di.core.KettleClientEnvironment;
import org.pentaho.di.core.exception.KettleException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** CWDI-164: the dialog banner per license state, and the portal link in banner and refusal. */
public class PluginLicenseBannerTest {

  @BeforeClass
  public static void init() throws Exception {
    KettleClientEnvironment.init();
  }

  @After
  public void restore() {
    PluginLicenseTestSupport.reset();
    System.clearProperty( PluginLicense.PORTAL_URL_PROPERTY );
  }

  @Test
  public void licensedHasNoBanner() {
    PluginLicenseTestSupport.allow();
    assertEquals( PluginLicense.State.LICENSED, PluginLicense.state() );
    assertFalse( PluginLicense.banner().isPresent() );
  }

  @Test
  public void endingSoonShowsTheDate() {
    PluginLicenseTestSupport.allowUntil( System.currentTimeMillis() + 5 * 86_400_000L );
    assertEquals( PluginLicense.State.EXPIRING, PluginLicense.state() );
    assertTrue( PluginLicense.banner().get(), PluginLicense.banner().get().contains( "ends on" ) );
  }

  @Test
  public void notLicensedOffersPreviewAndTrial() {
    PluginLicenseTestSupport.deny( "ENTITLEMENT_MISSING" );
    assertEquals( PluginLicense.State.NOT_LICENSED, PluginLicense.state() );
    String banner = PluginLicense.banner().get();
    assertTrue( banner, banner.contains( "100 rows" ) && banner.contains( PluginLicense.ENTITLEMENT_ID ) );
    assertTrue( banner, banner.contains( "license portal" ) && !banner.contains( "<a" ) ); // no portal configured
  }

  @Test
  public void pdiWithoutTheRuntimeSaysSo() {
    PluginLicenseTestSupport.missingRuntime();
    assertEquals( PluginLicense.State.NO_RUNTIME, PluginLicense.state() );
    assertTrue( PluginLicense.banner().get().contains( "no plugin licensing" ) );
  }

  @Test
  public void configuredPortalIsLinkedInBannerAndRefusal() {
    System.setProperty( PluginLicense.PORTAL_URL_PROPERTY, "https://portal.test/request" );
    PluginLicenseTestSupport.deny( "ENTITLEMENT_MISSING" );
    assertTrue( PluginLicense.banner().get().contains( "<a href=\"https://portal.test/request\">" ) );
    try {
      PluginLicense.require( "step" );
      fail( "expected a refusal" );
    } catch ( KettleException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( "https://portal.test/request" ) );
    }
  }
}
