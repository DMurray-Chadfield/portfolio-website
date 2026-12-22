import { Link } from "react-router-dom"
import { getLegalConfig, privacyEffectiveDate } from "../content/legal"

function PrivacyPage() {
  const { privacyContactEmail, hostingProvider, emailProvider } = getLegalConfig()

  return (
    <section className="legal-page">
      <h1>Privacy Policy</h1>
      <p className="legal-meta">Effective date: {privacyEffectiveDate}</p>

      <p>
        This policy describes the account data this site stores and what it is
        used for. It reflects the actual behavior of the product. It is not
        jurisdiction-specific certification or legal advice: final legal review
        and operator approval are required before public launch.
      </p>

      <h2>Account data we store</h2>
      <ul>
        <li>
          Your email address, used for sign-in, email verification, password
          reset (including sending reset links when you request one), and
          essential account messages.
        </li>
        <li>An optional name, if you choose to provide one.</li>
        <li>
          Your password, stored only as a BCrypt hash. Passwords are never
          stored in plaintext.
        </li>
        <li>Account creation and update timestamps.</li>
        <li>The Terms of Service version you accepted and the time of acceptance.</li>
        <li>
          Email verification tokens, stored only as SHA-256 hashes of the raw
          token. Each token is valid for 24 hours. A token is deleted once it
          is used, when an expired token is cleaned up during a later account
          email or account operation, or when the account is deleted.
        </li>
        <li>
          Password-reset tokens, stored only as SHA-256 hashes of the raw
          token. Each token is valid for 1 hour. A token is deleted once a
          password reset succeeds, along with all other reset tokens for the
          account; when an expired token is cleaned up during a later password
          reset request or reset attempt; or when the account is deleted.
        </li>
      </ul>

      <h2>Cookies</h2>
      <p>
        The account sign-in flow uses one essential session cookie named
        user-session, whose value is encrypted and signed, to keep you signed
        in. Legacy and admin session management may also set strictly necessary
        session or remember-me cookies, such as JSESSIONID and
        REMEMBER_ME_KOTLINBOOK. All of these cookies are strictly necessary for
        sign-in and session handling: no analytics, advertising, or marketing
        cookies are set.
      </p>

      <h2>Hosting, email delivery, and logs</h2>
      <dl className="legal-facts">
        <div>
          <dt>Hosting provider</dt>
          <dd>{hostingProvider}</dd>
        </div>
        <div>
          <dt>Email (SMTP) provider</dt>
          <dd>{emailProvider}</dd>
        </div>
        <div>
          <dt>Privacy contact</dt>
          <dd>{privacyContactEmail}</dd>
        </div>
      </dl>
      <p>
        The site is hosted by the hosting provider named above, and account
        emails are delivered over SMTP by the email provider named above. Both
        providers keep standard technical logs (for example IP addresses,
        timestamps, and request or delivery metadata) under their own policies.
        Deletion requests and privacy questions go to the contact address
        above.
      </p>

      <h2>Google Fonts</h2>
      <p>
        This site loads its typefaces through the Google Fonts stylesheet
        (fonts.googleapis.com), so your browser requests that stylesheet from
        Google whenever you visit a page. Google may receive standard request
        data such as your IP address and may keep its own logs.
      </p>

      <h2>Retention and deletion</h2>
      <p>
        Account data is kept until the account is deleted. You can request
        deletion of your account through the contact address above. Deletion
        removes your user record, its verification tokens, and its
        password-reset tokens; shared content you created is kept with the
        author reference removed. Database backups taken before the deletion
        can retain a copy of the data until they rotate out under the
        operator&apos;s backup-retention policy.
      </p>

      <p className="legal-note">
        Values shown as &quot;Not configured&quot; are deployment placeholders.
        Real operator-supplied contact and provider details must replace them,
        and this copy must pass final legal review and operator approval,
        before public launch.
      </p>

      <p>
        See the <Link to="/terms">Terms of Service</Link> for the conditions of
        using the site.
      </p>
    </section>
  )
}

export default PrivacyPage
