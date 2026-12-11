import { Link } from "react-router-dom"
import {
  getLegalConfig,
  notConfiguredLabel,
  termsEffectiveDate,
  termsVersion
} from "../content/legal"

function TermsPage() {
  const { privacyContactEmail } = getLegalConfig()

  return (
    <section className="legal-page">
      <h1>Terms of Service</h1>
      <p className="legal-meta">Version: {termsVersion}</p>
      <p className="legal-meta">Effective date: {termsEffectiveDate}</p>

      <p>
        These terms reflect the actual behavior of the product. They are not
        jurisdiction-specific certification or legal advice: final legal review
        and operator approval are required before public launch.
      </p>

      <h2>Acceptance</h2>
      <p>
        Creating an account requires accepting this version of the terms. The
        Terms of Service version you accepted and the time of acceptance are
        stored with your account. Accepting these Terms is not consent to
        marketing.
      </p>

      <h2>Your account</h2>
      <ul>
        <li>
          You must provide an email address you control and verify it within 24
          hours of each verification link. Unverified accounts cannot sign in.
        </li>
        <li>
          You are responsible for keeping your password confidential and for
          the activity on your account.
        </li>
      </ul>

      <h2>Acceptable use</h2>
      <p>
        Use the site only for lawful purposes. Do not attempt to disrupt the
        service, access accounts that are not yours, or abuse the account email
        system (for example through signup or resend automation).
      </p>

      <h2>Privacy</h2>
      <p>
        The Privacy Policy explains how account data is handled. The Privacy
        Policy is informational and is not bundled with this acceptance.
      </p>
      <p>
        Read the <Link to="/privacy">Privacy Policy</Link>. Questions about data
        handling go to the contact below.
      </p>

      <h2>Availability and changes</h2>
      <p>
        The site is provided as is and may change, be interrupted, or be
        discontinued. Material changes to these terms will be published here
        with a new version and effective date.
      </p>

      <h2>Contact</h2>
      <p>
        Questions about these terms:{" "}
        <span className="legal-contact">{privacyContactEmail}</span>
      </p>
      {privacyContactEmail === notConfiguredLabel && (
        <p className="legal-note">
          Values shown as “Not configured” are deployment
          placeholders. Real operator-supplied contact and provider details
          must replace them, and this copy must pass final legal review and
          operator approval, before public launch.
        </p>
      )}
    </section>
  )
}

export default TermsPage
