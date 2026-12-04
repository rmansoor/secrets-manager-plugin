package com.crosswalkdata.di.job.entries.secrets;

import org.pentaho.di.core.exception.KettleException;
import org.pentaho.di.i18n.BaseMessages;
import org.pentaho.di.license.EntitlementId;
import org.pentaho.di.license.LicenseEnforcement;
import org.pentaho.di.license.LicenseException;

/**
 * The single license gate for this plugin. Every execution path (step start, schema reads from the dialog) calls
 * {@link #require(String)} before opening DuckDB or touching a file, and stops when it throws.
 *
 * <p>The check runs on every call: nothing is cached, so expiry and newly installed activations are seen by the next
 * execution. There is deliberately no switch, property or environment variable that skips it.</p>
 */
public final class PluginLicense {

  /** The permanent catalog id of this plugin's entitlement. */
  public static final String ENTITLEMENT_ID = "plugin.secrets-manager";

  private static final Class<?> PKG = PluginLicense.class;

  /** The decision source; replaced only by tests in this package. {@code null} means PDI's licensing runtime. */
  interface Gate {
    void require( String entitlementId ) throws KettleException;
  }

  private static volatile Gate gate;

  private PluginLicense() {
  }

  /**
   * Allows the calling operation, or throws with a message that can be shown to the user as-is.
   *
   * @param operation what is about to run, for the message (for example the step name)
   */
  public static void require( String operation ) throws KettleException {
    Gate replacement = gate;
    try {
      if ( replacement == null ) {
        // Loads PDI's licensing classes only here, inside the try, so a PDI without them is reported clearly.
        HostRuntime.require( ENTITLEMENT_ID );
      } else {
        replacement.require( ENTITLEMENT_ID );
      }
    } catch ( LinkageError incompatible ) {
      // This PDI does not ship the plugin-licensing runtime (or ships an older one). Refuse; never run unlicensed.
      throw new KettleException( BaseMessages.getString( PKG, "PluginLicense.IncompatibleRuntime", operation,
        ENTITLEMENT_ID ), incompatible );
    } catch ( KettleException denied ) {
      throw new KettleException( BaseMessages.getString( PKG, "PluginLicense.Denied", operation, ENTITLEMENT_ID,
        denied.getSuperMessage() ) );
    }
  }

  static void setGateForTests( Gate replacement ) {
    gate = replacement;
  }

  /**
   * Everything that touches PDI's licensing classes. Kept in its own class so that, on a PDI without them, the
   * failure surfaces as a {@link LinkageError} inside {@link #require(String)} instead of when the step loads.
   */
  static final class HostRuntime {
    private HostRuntime() {
    }

    static void require( String entitlementId ) throws KettleException {
      try {
        LicenseEnforcement.requireEntitlement( EntitlementId.of( entitlementId ) );
      } catch ( LicenseException e ) {
        throw new KettleException( e.getMessage() );
      }
    }
  }
}
