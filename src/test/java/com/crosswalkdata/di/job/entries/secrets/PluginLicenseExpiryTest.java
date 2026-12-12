package com.crosswalkdata.di.job.entries.secrets;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.pentaho.di.core.KettleClientEnvironment;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** CWDI-165: renewal warning in the last 30 days; never for perpetual, distant, ended or unreadable terms. */
public class PluginLicenseExpiryTest {

  private static final long DAY = 86_400_000L;
  private static final long NOW = 1_800_000_000_000L;

  @BeforeClass
  public static void init() throws Exception {
    KettleClientEnvironment.init();
  }

  @After
  public void restore() {
    PluginLicenseTestSupport.reset();
  }

  @Test
  public void warnsInTheLastThirtyDays() {
    PluginLicenseTestSupport.allowUntil( NOW + 10 * DAY - 1000 );
    Optional<String> notice = PluginLicense.expiryNotice( "step", NOW );
    assertTrue( notice.isPresent() );
    assertTrue( notice.get(), notice.get().contains( PluginLicense.ENTITLEMENT_ID ) && notice.get().contains( "in 10 day" ) );
  }

  @Test
  public void silentWhenFarAwayPerpetualOrEnded() {
    PluginLicenseTestSupport.allowUntil( NOW + 31 * DAY );
    assertFalse( PluginLicense.expiryNotice( "step", NOW ).isPresent() );
    PluginLicenseTestSupport.allowUntil( 0 );
    assertFalse( PluginLicense.expiryNotice( "step", NOW ).isPresent() );
    PluginLicenseTestSupport.allowUntil( NOW - DAY );
    assertFalse( PluginLicense.expiryNotice( "step", NOW ).isPresent() );
  }

  @Test
  public void neverBlocksWhenTheEndDateCannotBeRead() {
    PluginLicenseTestSupport.missingRuntime();
    assertEquals( Optional.empty(), PluginLicense.expiryNotice( "step", NOW ) );
  }
}
