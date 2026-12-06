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

    /** When the grant ends (epoch ms), 0 when perpetual. */
    default long deadline( String entitlementId ) throws Exception {
      return 0L;
    }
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
        ENTITLEMENT_ID ) + portalSuffix(), incompatible );
    } catch ( KettleException denied ) {
      throw new KettleException( BaseMessages.getString( PKG, "PluginLicense.Denied", operation, ENTITLEMENT_ID,
        denied.getSuperMessage() ) + portalSuffix() );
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
    Allowance allowance = forExecution( step.getStepname(), preview, previewable );
    if ( allowance == Allowance.FULL ) {
      expiryNotice( step.getStepname() ).ifPresent( step::logBasic ); // renewal reminder; never blocks
    }
    return allowance;
  }

  /** The log line for a capped preview, naming the plugin and how to get it licensed. */
  public static String previewNotice( String operation ) {
    return BaseMessages.getString( PKG, "PluginLicense.PreviewCapped", operation, ENTITLEMENT_ID,
      String.valueOf( PREVIEW_ROWS ) ) + portalSuffix();
  }

  /** Days before the end of a grant (or of core, whichever is first) when runs start warning (CWDI-165). */
  public static final int EXPIRY_WARNING_DAYS = 30;

  /**
   * A renewal warning when this plugin's license ends within {@link #EXPIRY_WARNING_DAYS} days, else empty. Never
   * throws and never blocks a run: any problem reading the end date means no warning.
   */
  public static java.util.Optional<String> expiryNotice( String operation ) {
    return expiryNotice( operation, System.currentTimeMillis() );
  }

  static java.util.Optional<String> expiryNotice( String operation, long now ) {
    long end;
    try {
      Gate replacement = gate;
      end = replacement == null ? HostRuntime.deadline( ENTITLEMENT_ID ) : replacement.deadline( ENTITLEMENT_ID );
    } catch ( Throwable unavailable ) {
      return java.util.Optional.empty();
    }
    long left = end - now;
    if ( end <= 0 || left <= 0 || left > EXPIRY_WARNING_DAYS * 86_400_000L ) {
      return java.util.Optional.empty(); // perpetual, already ended (the run is refused elsewhere), or not soon
    }
    long days = ( left + 86_399_999L ) / 86_400_000L;
    String date = java.time.Instant.ofEpochMilli( end ).atZone( java.time.ZoneId.systemDefault() ).toLocalDate().toString();
    return java.util.Optional.of( BaseMessages.getString( PKG, "PluginLicense.ExpirySoon", operation, ENTITLEMENT_ID,
      date, String.valueOf( days ) ) );
  }

  /** Kettle variable / system property with the license portal's trial page (for example in kettle.properties). */
  public static final String PORTAL_URL_PROPERTY = "CROSSWALK_LICENSE_PORTAL_URL";

  /** This plugin's license on this machine, for the dialog banner (CWDI-164). */
  public enum State {
    /** Licensed, not ending within {@link #EXPIRY_WARNING_DAYS} days: no banner. */
    LICENSED,
    /** Licensed, ending within {@link #EXPIRY_WARNING_DAYS} days (trials always are). */
    EXPIRING,
    /** No grant, an expired grant, or no activation: design and preview only. */
    NOT_LICENSED,
    /** A PDI without the plugin-licensing runtime (for example PDI CE): design and preview only. */
    NO_RUNTIME
  }

  /** The license portal's trial/request page when configured ({@link #PORTAL_URL_PROPERTY}), else empty. */
  public static java.util.Optional<String> portalUrl() {
    String url = org.pentaho.di.core.util.EnvUtil.getSystemProperty( PORTAL_URL_PROPERTY );
    return url == null || url.trim().isEmpty() ? java.util.Optional.empty() : java.util.Optional.of( url.trim() );
  }

  /** Decides the license state now; never throws. */
  public static State state() {
    Gate replacement = gate;
    try {
      if ( replacement == null ) {
        HostRuntime.require( ENTITLEMENT_ID );
      } else {
        replacement.require( ENTITLEMENT_ID );
      }
    } catch ( LinkageError noRuntime ) {
      return State.NO_RUNTIME;
    } catch ( Exception denied ) {
      return State.NOT_LICENSED;
    }
    return expiryNotice( "" ).isPresent() ? State.EXPIRING : State.LICENSED;
  }

  /**
   * The dialog banner, with an SWT Link {@code <a href="...">} to the trial page when one is configured; empty when
   * licensed and not ending soon.
   */
  public static java.util.Optional<String> banner() {
    State state = state();
    String text;
    switch ( state ) {
      case LICENSED:
        return java.util.Optional.empty();
      case EXPIRING:
        text = expiryNotice( BaseMessages.getString( PKG, "PluginLicense.Banner.License" ) ).orElse( "" );
        break;
      case NO_RUNTIME:
        text = BaseMessages.getString( PKG, "PluginLicense.Banner.NoRuntime", "", ENTITLEMENT_ID, String.valueOf( PREVIEW_ROWS ) );
        break;
      default:
        text = BaseMessages.getString( PKG, "PluginLicense.Banner.NotLicensed", "", ENTITLEMENT_ID, String.valueOf( PREVIEW_ROWS ) );
    }
    String action = portalUrl()
      .map( url -> BaseMessages.getString( PKG, state == State.EXPIRING ? "PluginLicense.Banner.RenewLink" : "PluginLicense.Banner.TrialLink",
        url.replace( "\"", "%22" ) ) )
      .orElse( BaseMessages.getString( PKG, state == State.EXPIRING ? "PluginLicense.Banner.RenewNoLink" : "PluginLicense.Banner.TrialNoLink" ) );
    return java.util.Optional.of( text.replace( "&", "&&" ) + " " + action );
  }

  /** " Start a 30-day trial or license it at <url>." when a portal is configured, else "". */
  static String portalSuffix() {
    return portalUrl().map( url -> " " + BaseMessages.getString( PKG, "PluginLicense.PortalLink", url ) ).orElse( "" );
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

    /** When the grant stops being usable (epoch ms; the earlier of core and plugin end), 0 when perpetual. */
    static long deadline( String entitlementId ) throws LicenseException {
      org.pentaho.di.license.EntitlementDecision d =
        LicenseEnforcement.inspectEntitlement( EntitlementId.of( entitlementId ) );
      return d.isAllowed() ? d.getEffectiveDeadline() : 0L;
    }
  }
}
