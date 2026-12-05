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

  /** Rows a step may send in a Spoon preview when this plugin is not licensed on the machine (CWDI-158). */
  public static final int PREVIEW_ROWS = 100;

  /** How one execution of a step may run. */
  public enum Allowance {
    /** Licensed: the whole job. */
    FULL,
    /** Not licensed, Spoon preview of a step that only reads or transforms rows: at most {@link #PREVIEW_ROWS}. */
    CAPPED
  }

  /**
   * Decides one execution. With the entitlement it runs in full. Without it (no grant, an expired grant, or a PDI
   * without the licensing runtime such as PDI CE) a Spoon preview of a previewable step may run capped at
   * {@link #PREVIEW_ROWS} rows, and anything else is refused with the same message as {@link #require(String)}.
   * Real runs (Spoon Run, Pan, Kitchen, Carte, the server) are never capped: they run in full or not at all.
   *
   * @param operation   what is about to run, for the message (for example the step name)
   * @param preview     true for a Spoon preview run ({@code Trans.isPreview()})
   * @param previewable true when the step has no side effect beyond its rows (no files written, offsets moved or
   *                    secrets read), so a capped preview is safe
   */
  public static Allowance forExecution( String operation, boolean preview, boolean previewable )
    throws KettleException {
    try {
      require( operation );
      return Allowance.FULL;
    } catch ( KettleException refused ) {
      if ( preview && previewable ) {
        return Allowance.CAPPED;
      }
      throw refused;
    }
  }

  /** {@link #forExecution(String, boolean, boolean)} for a running step: its name, and whether it is a preview. */
  public static Allowance forStep( org.pentaho.di.trans.step.BaseStep step, boolean previewable )
    throws KettleException {
    boolean preview = step.getTrans() != null && step.getTrans().isPreview();
    return forExecution( step.getStepname(), preview, previewable );
  }

  /** The log line for a capped preview, naming the plugin and how to get it licensed. */
  public static String previewNotice( String operation ) {
    return BaseMessages.getString( PKG, "PluginLicense.PreviewCapped", operation, ENTITLEMENT_ID,
      String.valueOf( PREVIEW_ROWS ) );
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
