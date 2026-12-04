package com.crosswalkdata.di.job.entries.secrets;

import org.pentaho.di.core.exception.KettleException;

/** Test-only access to the license gate. Lives in the test tree, so it is never packaged. */
public final class PluginLicenseTestSupport {
  private PluginLicenseTestSupport() {
  }

  public static void allow() {
    PluginLicense.setGateForTests( id -> { } );
  }

  public static void deny( String reason ) {
    PluginLicense.setGateForTests( id -> {
      throw new KettleException( reason );
    } );
  }

  public static void missingRuntime() {
    PluginLicense.setGateForTests( id -> {
      throw new NoClassDefFoundError( "org/pentaho/di/license/LicenseEnforcement" );
    } );
  }

  /** Back to PDI's real licensing runtime. */
  public static void reset() {
    PluginLicense.setGateForTests( null );
  }
}
