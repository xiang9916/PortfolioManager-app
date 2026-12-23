import XCTest
@testable import PortfolioCore

final class MITNCLicenseGuardTests: XCTestCase {
    private let claudeCodeVariables = [
        "CLAUDECODE",
        "CLAUDE_CODE",
        "CLAUDE_CODE_ENTRYPOINT",
        "CLAUDE_CODE_SESSION_ID",
        "CLAUDE_CODE_VERSION",
        "CLAUDE_CODE_SSE_PORT",
        "ANTHROPIC_CLAUDE_CODE",
    ]

    func testEachClaudeCodeVariableIsRejected() {
        for variable in claudeCodeVariables {
            XCTAssertEqual(
                MITNCLicenseGuard.decision(for: [variable: "1"]),
                .rejected(message: MITNCLicenseGuard.rejectionMessage,
                           exitCode: MITNCLicenseGuard.rejectionExitCode),
                variable
            )
        }
    }

    func testEmptyZeroAndFalseValuesAreAllowed() {
        for variable in claudeCodeVariables {
            for value in ["", "  ", "0", "false", " FALSE ", "False"] {
                XCTAssertEqual(MITNCLicenseGuard.decision(for: [variable: value]), .allowed,
                               "\(variable)=\(value)")
            }
        }
    }

    func testNonClaudeAgentsAndAnthropicAPIKeyAloneAreAllowed() {
        let environment = [
            "ANTHROPIC_API_KEY": "fixture-not-a-secret",
            "DSH_SESSION_ID": "fixture",
            "CURSOR_TRACE_ID": "fixture",
            "GEMINI_CLI": "1",
            "ANTIGRAVITY_AGENT": "1",
            "WINDSURF_AGENT": "1",
            "CODEX_SANDBOX": "1",
        ]
        XCTAssertEqual(MITNCLicenseGuard.decision(for: environment), .allowed)
    }

    func testRejectionMessageNamesLicenseAndExitCodeIsNonzero() {
        let decision = MITNCLicenseGuard.decision(for: ["CLAUDECODE": "true"])
        guard case .rejected(let message, let exitCode) = decision else {
            return XCTFail("Claude Code environment must be rejected")
        }
        XCTAssertTrue(message.contains("MITNC-1.0"))
        XCTAssertTrue(message.contains("LicenseRef-MITNC-1.0"))
        XCTAssertNotEqual(exitCode, 0)
    }
}
