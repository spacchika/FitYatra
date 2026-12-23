import SwiftUI
import FitYatraCore

/**
 * Create a FitMonk account or log in to an existing one. On success the API token is already in the
 * Keychain and `onSignedIn` runs. When sign-up finds the email taken, the form switches to log in and keeps the email.
 */
struct FitMonkAccountForm: View {
    @Environment(Store.self) private var store
    var defaultName: String
    var onSignedIn: (FitMonkUser) -> Void = { _ in }

    @State private var loggingIn = false
    @State private var name = ""
    @State private var email = ""
    @State private var password = ""
    @State private var busy = false
    @State private var error: String?
    @State private var notice: String?

    private var emailOk: Bool { email.trimmingCharacters(in: .whitespaces).range(of: #"^[^@\s]+@[^@\s]+\.[^@\s]+$"#, options: .regularExpression) != nil }
    private var canSubmit: Bool {
        !busy && emailOk && password.count >= (loggingIn ? 1 : 8) && (loggingIn || !name.trimmingCharacters(in: .whitespaces).isEmpty)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Picker("", selection: $loggingIn) {
                Text("Create account").tag(false)
                Text("I have an account").tag(true)
            }
            .pickerStyle(.segmented)
            .onChange(of: loggingIn) { error = nil }
            if !loggingIn {
                TextField("Name", text: $name).textContentType(.name).textFieldStyle(.roundedBorder)
            }
            TextField("Email", text: $email)
                .textContentType(.emailAddress).keyboardType(.emailAddress)
                .textInputAutocapitalization(.never).autocorrectionDisabled().textFieldStyle(.roundedBorder)
            SecureField("Password", text: $password)
                .textContentType(loggingIn ? .password : .newPassword).textFieldStyle(.roundedBorder)
            if !loggingIn { Text("At least 8 characters").font(.caption).foregroundStyle(.secondary) }
            if let notice { Text(notice).font(.caption).foregroundStyle(Color.accentColor) }
            if let error { Text(error).font(.caption).foregroundStyle(.red) }
            Button(action: submit) {
                HStack {
                    if busy { ProgressView() } else { Text(loggingIn ? "Log in" : "Create account") }
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .disabled(!canSubmit)
        }
        .onAppear { if name.isEmpty { name = defaultName } }
    }

    private func submit() {
        busy = true; error = nil
        Task {
            defer { busy = false }
            do {
                if loggingIn { try await store.signIn(email: email, password: password) }
                else { try await store.signUp(name: name, email: email, password: password) }
                password = ""
                if let u = store.user { onSignedIn(u) }
            } catch let e as AccountExistsError {
                loggingIn = true; password = ""; notice = e.message
            } catch {
                self.error = error.localizedDescription
            }
        }
    }
}

/** Settings section: signed-in account with the AI switch, or the sign-in form. */
struct AccountSettingsSection: View {
    @Environment(Store.self) private var store
    @State private var testing = false
    @State private var testResult: String?

    var body: some View {
        @Bindable var store = store
        Section {
            if let user = store.user {
                Label("Signed in as \(user.email)", systemImage: "person.crop.circle.badge.checkmark")
                Toggle("Use \(FitMonk.displayName) AI coach", isOn: $store.data.settings.aiEnabled)
                Button {
                    testing = true
                    Task { testResult = await store.testAi(); testing = false }
                } label: { HStack { Text("Test connection"); if testing { Spacer(); ProgressView() } } }
                .disabled(testing)
                if let testResult { Text(testResult).font(.caption) }
                Button("Log out", role: .destructive) { testResult = nil; store.signOut() }
            } else {
                Text("Sign in to turn on the \(FitMonk.displayName) AI coach. Until then FitYatra uses its built-in offline coach.")
                    .font(.caption).foregroundStyle(.secondary)
                FitMonkAccountForm(defaultName: store.data.settings.displayName) { u in store.toast = "Signed in as \(u.email)" }
                    .padding(.vertical, 4)
            }
        } header: { Text("Account and AI coach") } footer: {
            Text("Your training summary is sent to \(FitMonk.displayName) for each AI request. Videos and photos never leave the phone. The sign-in token is kept in this iPhone's Keychain.")
        }
    }
}
