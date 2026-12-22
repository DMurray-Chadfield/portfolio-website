import { Navigate, Route, Routes, useLocation } from "react-router-dom"
import Footer from "./components/Footer"
import Navbar from "./components/Navbar"
import ProtectedRoute from "./components/ProtectedRoute"
import { GurpsCharacterProvider } from "./context/GurpsCharacterContext"
import { KitchenProvider } from "./context/KitchenContext"
import ForgotPasswordPage from "./pages/ForgotPasswordPage"
import LandingPage from "./pages/LandingPage"
import LoginPage from "./pages/LoginPage"
import ProfilePage from "./pages/ProfilePage"
import ResendVerificationPage from "./pages/ResendVerificationPage"
import ResetPasswordPage from "./pages/ResetPasswordPage"
import SignupPage from "./pages/SignupPage"
import VerifyEmailPage from "./pages/VerifyEmailPage"
import PrivacyPage from "./pages/PrivacyPage"
import TermsPage from "./pages/TermsPage"
import RoyalTreePage from "./pages/royalTree/RoyalTreePage"
import GurpsCreatorPage from "./pages/gurps/GurpsCreatorPage"
import KitchenLayout from "./pages/kitchen/KitchenLayout"
import KitchenInventoryPage from "./pages/kitchen/KitchenInventoryPage"
import ShoppingListPage from "./pages/kitchen/ShoppingListPage"
import ShoppingHistoryPage from "./pages/kitchen/ShoppingHistoryPage"
import ShoppingListDetailPage from "./pages/kitchen/ShoppingListDetailPage"
import KitchenPrintPage from "./pages/kitchen/KitchenPrintPage"

function App() {
  const { pathname } = useLocation()
  const mainClassName = pathname === "/family-tree" ? "app-main app-main-family-tree" : "app-main"

  return (
    <div className="app">
      <Navbar />
      <main className={mainClassName}>
        <Routes>
          <Route path="/" element={<LandingPage />} />
          <Route path="/login" element={<LoginPage />} />
          <Route path="/signup" element={<SignupPage />} />
          <Route path="/forgot-password" element={<ForgotPasswordPage />} />
          <Route path="/reset-password" element={<ResetPasswordPage />} />
          <Route
            path="/resend-verification"
            element={<ResendVerificationPage />}
          />
          <Route path="/verify-email" element={<VerifyEmailPage />} />
          <Route
            path="/profile"
            element={
              <ProtectedRoute>
                <ProfilePage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/gurps"
            element={
              <GurpsCharacterProvider>
                <GurpsCreatorPage />
              </GurpsCharacterProvider>
            }
          />
          <Route path="/family-tree" element={<RoyalTreePage />} />
          <Route
            path="/kitchen"
            element={
              <ProtectedRoute requireKitchen={true}>
                <KitchenProvider>
                  <KitchenLayout />
                </KitchenProvider>
              </ProtectedRoute>
            }
          >
            <Route index element={<Navigate to="inventory" replace />} />
            <Route path="inventory" element={<KitchenInventoryPage />} />
            <Route path="shopping" element={<ShoppingListPage />} />
            <Route path="history" element={<ShoppingHistoryPage />} />
            <Route path="history/:listId" element={<ShoppingListDetailPage />} />
            <Route path="print/:listId" element={<KitchenPrintPage />} />
          </Route>
          <Route path="/privacy" element={<PrivacyPage />} />
          <Route path="/terms" element={<TermsPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
      <Footer />
    </div>
  )
}

export default App
