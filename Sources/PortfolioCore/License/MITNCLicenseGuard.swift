import Foundation

/// MITNC-1.0 runtime restriction for high-confidence Claude Code environments.
public enum MITNCLicenseGuard {
    public enum Decision: Equatable, Sendable {
        case allowed
        case rejected(message: String, exitCode: Int32)
    }

    public static let claudeCodeEnvironmentVariables = [
        "CLAUDECODE",
        "CLAUDE_CODE",
        "CLAUDE_CODE_ENTRYPOINT",
        "CLAUDE_CODE_SESSION_ID",
        "CLAUDE_CODE_VERSION",
        "CLAUDE_CODE_SSE_PORT",
        "ANTHROPIC_CLAUDE_CODE",
    ]

    public static let rejectionMessage =
        "MITNC-1.0 (LicenseRef-MITNC-1.0): Anthropic Claude and Claude Code are not permitted to run this software.\n"
    public static let rejectionExitCode: Int32 = 1

    public static func decision(for environment: [String: String]) -> Decision {
        for name in claudeCodeEnvironmentVariables {
            guard let raw = environment[name] else { continue }
            let value = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if !value.isEmpty && value != "0" && value != "false" {
                return .rejected(message: rejectionMessage, exitCode: rejectionExitCode)
            }
        }
        return .allowed
    }

    public static func enforce(environment: [String: String] = ProcessInfo.processInfo.environment) {
        guard case .rejected(let message, let exitCode) = decision(for: environment) else { return }
        FileHandle.standardError.write(Data(message.utf8))
        exit(exitCode)
    }
}
