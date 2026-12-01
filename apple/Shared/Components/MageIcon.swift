import SwiftUI

/// A Mage icon with its outline (inactive) and filled (active) forms, drawn from SVG path data.
struct MageIcon {
    struct Glyph {
        let viewBox: CGFloat
        let paths: [String]
    }

    let outline: Glyph
    let filled: Glyph?
}

struct MageIconView: View {
    let icon: MageIcon
    var active = false
    var size: CGFloat = 22

    var body: some View {
        Group {
            if active, let filled = icon.filled {
                GlyphShape(glyph: filled).fill(style: FillStyle(eoFill: false))
            } else {
                GlyphShape(glyph: icon.outline)
                    .stroke(style: StrokeStyle(lineWidth: 1.5 * size / 24, lineCap: .round, lineJoin: .round))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

private struct GlyphShape: Shape {
    let glyph: MageIcon.Glyph

    func path(in rect: CGRect) -> Path {
        var combined = Path()
        for data in glyph.paths {
            combined.addPath(SVGPath.parse(data))
        }
        let scale = min(rect.width, rect.height) / glyph.viewBox
        return combined.applying(
            CGAffineTransform(translationX: rect.minX, y: rect.minY).scaledBy(x: scale, y: scale)
        )
    }
}

/// Parses SVG path data (M, L, H, V, C, S, Q, T, Z in both cases). Arcs are not used by Mage icons.
enum SVGPath {
    static func parse(_ data: String) -> Path {
        var path = Path()
        var scanner = Tokens(data)
        var current = CGPoint.zero
        var start = CGPoint.zero
        var lastControl: CGPoint?
        var command: Character = "M"

        while let next = scanner.nextCommandOrNumber() {
            if case .command(let c) = next { command = c } else { scanner.pushBack() }
            let relative = command.isLowercase
            func point() -> CGPoint {
                let x = scanner.number(), y = scanner.number()
                return relative ? CGPoint(x: current.x + x, y: current.y + y) : CGPoint(x: x, y: y)
            }
            switch command.uppercased().first! {
            case "M":
                current = point(); start = current
                path.move(to: current)
                command = relative ? "l" : "L"
                lastControl = nil
            case "L":
                current = point(); path.addLine(to: current); lastControl = nil
            case "H":
                let x = scanner.number()
                current.x = relative ? current.x + x : x
                path.addLine(to: current); lastControl = nil
            case "V":
                let y = scanner.number()
                current.y = relative ? current.y + y : y
                path.addLine(to: current); lastControl = nil
            case "C":
                let c1 = point(), c2 = point(), end = point()
                path.addCurve(to: end, control1: c1, control2: c2)
                lastControl = c2; current = end
            case "S":
                let c1 = reflect(lastControl, around: current)
                let c2 = point(), end = point()
                path.addCurve(to: end, control1: c1, control2: c2)
                lastControl = c2; current = end
            case "Q":
                let c = point(), end = point()
                path.addQuadCurve(to: end, control: c)
                lastControl = c; current = end
            case "T":
                let c = reflect(lastControl, around: current)
                let end = point()
                path.addQuadCurve(to: end, control: c)
                lastControl = c; current = end
            case "Z":
                path.closeSubpath(); current = start; lastControl = nil
            default:
                return path
            }
        }
        return path
    }

    private static func reflect(_ control: CGPoint?, around point: CGPoint) -> CGPoint {
        guard let control else { return point }
        return CGPoint(x: 2 * point.x - control.x, y: 2 * point.y - control.y)
    }

    private struct Tokens {
        enum Token { case command(Character), number }

        private let chars: [Character]
        private var index = 0
        private var lastStart = 0

        init(_ data: String) { chars = Array(data) }

        mutating func nextCommandOrNumber() -> Token? {
            skipSeparators()
            guard index < chars.count else { return nil }
            lastStart = index
            let c = chars[index]
            if c.isLetter && c != "e" && c != "E" {
                index += 1
                if c == "Z" || c == "z" { return .command(c) }
                return .command(c)
            }
            return .number
        }

        mutating func pushBack() { index = lastStart }

        mutating func number() -> CGFloat {
            skipSeparators()
            let begin = index
            var seenDot = false
            if index < chars.count, chars[index] == "-" || chars[index] == "+" { index += 1 }
            while index < chars.count {
                let c = chars[index]
                if c.isNumber { index += 1 }
                else if c == ".", !seenDot { seenDot = true; index += 1 }
                else if c == "e" || c == "E" {
                    index += 1
                    if index < chars.count, chars[index] == "-" || chars[index] == "+" { index += 1 }
                } else { break }
            }
            return CGFloat(Double(String(chars[begin..<index])) ?? 0)
        }

        private mutating func skipSeparators() {
            while index < chars.count, chars[index] == " " || chars[index] == "," || chars[index].isNewline {
                index += 1
            }
        }
    }
}
