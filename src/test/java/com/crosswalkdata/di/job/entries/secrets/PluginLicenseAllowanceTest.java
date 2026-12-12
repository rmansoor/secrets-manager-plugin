package com.crosswalkdata.di.job.entries.secrets;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.pentaho.di.core.KettleClientEnvironment;
import org.pentaho.di.core.exception.KettleException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** CWDI-160: full when licensed; a capped Spoon preview when not; never a capped real run. */
public class PluginLicenseAllowanceTest {

  @BeforeClass
  public static void init() throws Exception {
    KettleClientEnvironment.init();
  }

  @After
  public void restore() {
    PluginLicenseTestSupport.reset();
  }

  @Test
  public void licensedRunsInFullInPreviewAndRealRuns() throws Exception {
    PluginLicenseTestSupport.allow();
    assertEquals( PluginLicense.Allowance.FULL, PluginLicense.forExecution( "step", false, true ) );
    assertEquals( PluginLicense.Allowance.FULL, PluginLicense.forExecution( "step", true, true ) );
    assertEquals( PluginLicense.Allowance.FULL, PluginLicense.forExecution( "step", true, false ) );
  }

  @Test
  public void notLicensedPreviewOfAPreviewableStepIsCapped() throws Exception {
    PluginLicenseTestSupport.deny( "ENTITLEMENT_MISSING" );
    assertEquals( PluginLicense.Allowance.CAPPED, PluginLicense.forExecution( "step", true, true ) );
    assertEquals( 100, PluginLicense.PREVIEW_ROWS );
  }

  @Test
  public void notLicensedRealRunIsRefusedNeverCapped() {
    PluginLicenseTestSupport.deny( "ENTITLEMENT_MISSING" );
    refused( false, true, "ENTITLEMENT_MISSING" );
  }

  @Test
  public void notLicensedPreviewOfASideEffectStepIsRefused() {
    PluginLicenseTestSupport.deny( "ENTITLEMENT_MISSING" );
    refused( true, false, "ENTITLEMENT_MISSING" );
  }

  /** PDI CE has no licensing runtime: design and capped preview only (product decision 5). */
  @Test
  public void pdiWithoutTheRuntimeGetsACappedPreviewButNoRealRun() throws Exception {
    PluginLicenseTestSupport.missingRuntime();
    assertEquals( PluginLicense.Allowance.CAPPED, PluginLicense.forExecution( "step", true, true ) );
    refused( false, true, "does not include plugin licensing" );
  }

  @Test
  public void previewNoticeNamesTheEntitlementAndTheCap() {
    String notice = PluginLicense.previewNotice( "step" );
    assertTrue( notice, notice.contains( PluginLicense.ENTITLEMENT_ID ) && notice.contains( "100" ) );
  }

  private static void refused( boolean preview, boolean previewable, String expected ) {
    try {
      PluginLicense.forExecution( "step", preview, previewable );
      fail( "expected a refusal" );
    } catch ( KettleException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( expected ) );
    }
  }
}
