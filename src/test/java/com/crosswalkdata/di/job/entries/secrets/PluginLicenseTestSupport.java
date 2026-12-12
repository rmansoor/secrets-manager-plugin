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

  /** Allowed, with the license ending at the given time (epoch ms; 0 = perpetual). */
  public static void allowUntil( long end ) {
    PluginLicense.setGateForTests( new PluginLicense.Gate() {
      @Override
      public void require( String id ) {
      }

      @Override
      public long deadline( String id ) {
        return end;
      }
    } );
  }

  /** Back to PDI's real licensing runtime. */
  public static void reset() {
    PluginLicense.setGateForTests( null );
  }
}
