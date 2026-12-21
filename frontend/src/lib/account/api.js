async function postJson(path, body) {
  let response
  let rawBody
  try {
    response = await fetch(path, {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify(body)
    })
    rawBody = await response.text()
  } catch {
    return {
      success: false,
      error: "Network error",
      code: null,
      message: null
    }
  }

  const payload = (() => {
    try {
      return JSON.parse(rawBody)
    } catch {
      return {}
    }
  })()

  if (!response.ok || payload.success !== true) {
    return {
      success: false,
      error: payload.error ?? `Request failed (${response.status})`,
      code: payload.code ?? null,
      message: null
    }
  }

  return {
    success: true,
    error: null,
    code: payload.code ?? null,
    message: payload.message ?? null
  }
}

export function signup({ email, password, name, tosAccepted }) {
  return postJson("/api/signup", {
    email,
    password,
    name: name && name.trim() !== "" ? name : null,
    tosAccepted: Boolean(tosAccepted)
  })
}

export function verifyEmail(token) {
  return postJson("/api/verify-email", { token })
}

export function resendVerification(email) {
  return postJson("/api/resend-verification", { email })
}

export function requestPasswordReset(email) {
  return postJson("/api/forgot-password", { email })
}

export function resetPassword({ token, password }) {
  return postJson("/api/reset-password", { token, password })
}
