// UnichatBar: the menu-bar item, drawn natively so it is as narrow as Apple's own (Java's TrayIcon adds a fixed
// 12pt margin on each side), with a template icon like Apple's own: one black shape that macOS paints for the
// menu bar's light or dark look and for the highlight while the menu is open. Unichat starts it and drives it through stdin, one tab-separated command per line:
//   tip <text>            tooltip
//   count <text>          beside the icon, the unread count, and a red dot on the icon; empty shows the icon alone
//   menu <n>              followed by n lines, each "item <tag> <enabled 0|1> <checked -1|0|1> <label>" or "sep"
//   open                  opens the menu as a right click would, or closes it if it is open (for tests)
//   press                 acts as a left click (for tests)
//   front <0|1>           brings Unichat's window to the front (bringUnichatForward): 0 its windows are programs of
//                         their own (Unichat is the core), 1 the window is in Unichat's own program
//   leftmenu <0|1>        1: a left click opens the menu too (the window is open and focused); 0: it brings the window ("show")
//   notify <chat id> <sound 0|1> <title> <body>   a system notification (Notification Center, Do Not Disturb…)
//   clear <chat id>       removes that chat's notifications (it was read)
//   hotkey <0|1>          turns the global shortcut (⌃⌥U) off or on
//   progress <f>          saving what chats receive: a ring on the icon's lower corner filled f (0..1), spinning while
//                         -1; empty takes it away
// It writes to stdout: "click <tag>" when a menu item is chosen, "show" on a left click of the icon while leftmenu is 0
// (a right click, or Control and click, always opens the menu), "open <chat id>" when a notification is clicked,
// "hotkey" when the global shortcut is pressed, "screen <1|0>" when the screen locks or the display sleeps (1) and when
// it's unlocked and awake again (0), only on a change (Unichat counts nobody seeing it while it's 1),
// "notify-auth <1|0>" when notifications become allowed or not (also later), and exits when stdin closes (the app quit or died).
// Notifications need it to run from its bundle (UnichatBar.app, built by native/build-bar.sh): that's what macOS
// shows ("Unichat") and asks permission for. A plain java process can't post them.
import AppKit
import Carbon.HIToolbox
import UserNotifications

/** One writer for stdout: menu clicks and notification callbacks come from different threads. */
let output = DispatchQueue(label: "stdout")
func emit(_ line: String) {
    output.async {
        print(line)
        fflush(stdout)
    }
}

/**
 * Brings Unichat's window to the front, when Unichat asks ("front"): after a click on the icon, a notification or the
 * shortcut, or Unichat opened again. Since macOS 14 an app can't bring itself forward: only the active app can hand its
 * turn to another (`yieldActivation`), and a click on the icon doesn't make this helper active. LaunchServices can make
 * an app active, but Unichat is two programs of one bundle (the core, this helper's parent, which has no window, and the
 * window's): opening Unichat's bundle activated the core and left the window behind. So LaunchServices opens this
 * helper's own bundle (no new copy: it makes this one active), and the helper, now active, hands its turn to the window:
 * to each program of Unichat's bundle besides the core (`windowHere` 0), or to the parent itself when the window is in it
 * (one program, `windowHere` 1), and to whichever of Unichat's starts next (a window on its way activates itself when it
 * shows). Then it says which app is in front ("bring forward: …"), the proof a real click needs.
 */
func bringUnichatForward(windowHere: Bool) {
    guard let parent = NSRunningApplication(processIdentifier: getppid()) else { return }
    let bundle = windowHere ? nil : unichatBundle(parent)
    let windows = windowHere ? [parent] : unichatWindows(of: bundle, besides: parent)
    let me = Bundle.main.bundleURL
    guard me.pathExtension == "app" else { // a bare helper: nothing for LaunchServices to open, the turn is handed if it's ours
        handTurn(to: windows, bundle: bundle, parent: parent, opened: "no bundle")
        return
    }
    let config = NSWorkspace.OpenConfiguration()
    config.activates = true
    config.createsNewApplicationInstance = false
    config.addsToRecentItems = false
    config.promptsUserIfNeeded = false
    NSWorkspace.shared.openApplication(at: me, configuration: config) { _, error in
        DispatchQueue.main.async {
            handTurn(to: windows, bundle: bundle, parent: parent,
                     opened: error.map { "helper not activated (\($0.localizedDescription))" } ?? "helper activated")
        }
    }
}

/**
 * Unichat's bundle id, when the core runs from Unichat.app; nil from sources: a plain `java` carries the JDK's own id
 * (net.java.openjdk.java), and every Java program on screen would be handed the turn.
 */
func unichatBundle(_ core: NSRunningApplication) -> String? {
    core.bundleURL?.pathExtension == "app" ? core.bundleIdentifier : nil // lesson-ok: helper-activates-the-core, only reads whether the core runs from Unichat.app; opens nothing
}

/** The programs of Unichat's bundle (`bundle`) other than the core (this helper's parent): its windows. */
func unichatWindows(of bundle: String?, besides core: NSRunningApplication) -> [NSRunningApplication] {
    guard let bundle else { return [] }
    return NSRunningApplication.runningApplications(withBundleIdentifier: bundle).filter { $0.processIdentifier != core.processIdentifier }
}

/**
 * This helper, active, hands its turn to `windows` and asks for each (the yield first, then the request: the order
 * macOS 14 wants), and to any program of `bundle` that asks later (a window still starting). macOS 13 has no turns: the
 * old request still works there. Logs, half a second later, which app came to the front.
 */
func handTurn(to windows: [NSRunningApplication], bundle: String?, parent: NSRunningApplication, opened: String) {
    let helperActive = NSRunningApplication.current.isActive
    var asked: [String] = []
    if #available(macOS 14.0, *) {
        if let bundle { NSApp.yieldActivation(toApplicationWithBundleIdentifier: bundle) }
        for w in windows {
            NSApp.yieldActivation(to: w)
            asked.append("\(w.processIdentifier) \(w.activate(from: NSRunningApplication.current, options: []) ? "allowed" : "refused")")
        }
    } else {
        for w in windows { asked.append("\(w.processIdentifier) \(w.activate(options: [.activateIgnoringOtherApps]) ? "allowed" : "refused")") }
    }
    let windowPids = Set(windows.map { $0.processIdentifier })
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) {
        let front = NSWorkspace.shared.frontmostApplication
        let pid = front?.processIdentifier ?? 0
        let who = windowPids.contains(pid) ? "Unichat's window"
            : pid == parent.processIdentifier ? "Unichat's core, not its window"
            : pid == NSRunningApplication.current.processIdentifier ? "this helper"
            : "another app (\(front?.localizedName ?? "none"))"
        emit("log\tbring forward: \(opened), helper active \(helperActive), windows asked [\(asked.joined(separator: ", "))], in front now \(pid): \(who)")
    }
}

final class Notes: NSObject, UNUserNotificationCenterDelegate {
    private let center = UNUserNotificationCenter.current()
    /** Only touched on the output queue. */
    private var lastReported: Bool?

    func setUp() {
        center.delegate = self
        center.requestAuthorization(options: [.alert, .sound]) { granted, _ in
            self.report(granted)
            // The first answer can be "no" even when the person clicks Allow, and System Settings can change it at
            // any time: keep asking, so Unichat follows without a restart.
            DispatchQueue.main.async {
                Timer.scheduledTimer(withTimeInterval: 15, repeats: true) { _ in self.check() }
            }
        }
    }

    private func check() {
        center.getNotificationSettings { settings in
            self.report(settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional)
        }
    }

    /** Tells Unichat only when the answer changes. */
    private func report(_ allowed: Bool) {
        output.async {
            if self.lastReported == allowed { return }
            self.lastReported = allowed
            print("notify-auth\t\(allowed ? 1 : 0)")
            fflush(stdout)
        }
    }

    func post(chat: String, sound: Bool, title: String, body: String) {
        let c = UNMutableNotificationContent()
        c.title = title
        c.body = body
        c.threadIdentifier = chat // grouped per chat in Notification Center
        c.userInfo = ["chat": chat]
        if sound { c.sound = .default }
        // One notification per chat: the chat's id as the request's replaces the last one (it alerts again). A new id per
        // message stacked them, and the first click on a stack only unfolds it: the chat didn't open until a second click.
        center.add(UNNotificationRequest(identifier: chat, content: c, trigger: nil)) { error in
            if let error { emit("notify-error\t\(error.localizedDescription)") }
        }
    }

    func clear(chat: String) {
        center.getDeliveredNotifications { delivered in
            let ids = delivered.filter { ($0.request.content.userInfo["chat"] as? String) == chat }.map { $0.request.identifier }
            self.center.removeDeliveredNotifications(withIdentifiers: ids)
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler done: @escaping () -> Void) {
        if let chat = response.notification.request.content.userInfo["chat"] as? String {
            emit("open\t\(chat)") // Unichat opens the chat and asks for "front"
        }
        done()
    }

    /** Shown even if this helper counts as frontmost (it never is: it has no windows). */
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        done([.banner, .list, .sound])
    }
}

/**
 * ⌃⌥U from any app: without a Dock icon Unichat isn't in ⌘Tab, and macOS has no way to be in one and not the other.
 * Carbon's hot keys are the ones that need no Accessibility permission.
 */
final class Hotkey {
    private var ref: EventHotKeyRef?
    private var installed = false

    func set(on: Bool) {
        if !on {
            if let ref { UnregisterEventHotKey(ref) }
            ref = nil
            return
        }
        if ref != nil { return }
        if !installed {
            var type = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
            InstallEventHandler(GetApplicationEventTarget(), { _, _, _ in
                emit("hotkey")
                return noErr
            }, 1, &type, nil, nil)
            installed = true
        }
        let id = EventHotKeyID(signature: OSType(0x554E4348), id: 1) // "UNCH"
        let status = RegisterEventHotKey(UInt32(kVK_ANSI_U), UInt32(controlKey | optionKey), id, GetApplicationEventTarget(), 0, &ref)
        emit(status == noErr ? "hotkey-ok" : "hotkey-error\t\(status)")
    }
}

/**
 * Whether the screen is away: locked (distributed notifications, as no public API says it) or the displays asleep.
 * Away while either holds; tells Unichat only when that changes. Every observer runs on the main thread.
 * Checked by hand only (a real lock and display sleep): native/CLAUDE.md.
 */
final class Screen: NSObject {
    private var locked = false
    private var asleep = false
    private var reported = false

    func watch() {
        // An accessory app counts as inactive: by default its distributed notifications wait until it's active, so a
        // lock could arrive late, after its unlock, and leave the screen away for good.
        let distributed = DistributedNotificationCenter.default()
        distributed.addObserver(self, selector: #selector(didLock), name: Notification.Name("com.apple.screenIsLocked"),
                                object: nil, suspensionBehavior: .deliverImmediately)
        distributed.addObserver(self, selector: #selector(didUnlock), name: Notification.Name("com.apple.screenIsUnlocked"),
                                object: nil, suspensionBehavior: .deliverImmediately)
        let workspace = NSWorkspace.shared.notificationCenter
        workspace.addObserver(self, selector: #selector(didSleep), name: NSWorkspace.screensDidSleepNotification, object: nil)
        workspace.addObserver(self, selector: #selector(didWake), name: NSWorkspace.screensDidWakeNotification, object: nil)
        // Started while locked: away from the start, not only at the next lock.
        let session = CGSessionCopyCurrentDictionary() as? [String: Any]
        if (session?["CGSSessionScreenIsLocked"] as? Bool) == true { set(locked: true) }
    }

    @objc private func didLock(_ n: Notification) { set(locked: true) }
    @objc private func didUnlock(_ n: Notification) { set(locked: false) }
    @objc private func didSleep(_ n: Notification) { set(asleep: true) }
    @objc private func didWake(_ n: Notification) { set(asleep: false) }

    private func set(locked: Bool? = nil, asleep: Bool? = nil) {
        if let locked { self.locked = locked }
        if let asleep { self.asleep = asleep }
        let away = self.locked || self.asleep
        if away == reported { return }
        reported = away
        emit("screen\t\(away ? 1 : 0)")
    }
}

/** A small ring that fills as saving goes on, spinning while nothing is done yet. Its own view, like the unread dot. */
final class Ring: NSView {
    var fraction: CGFloat = -1 {
        didSet {
            spin(fraction < 0)
            needsDisplay = true
        }
    }
    private var angle: CGFloat = 90
    private var timer: Timer?

    private func spin(_ on: Bool) {
        if on, timer == nil {
            timer = Timer.scheduledTimer(withTimeInterval: 0.08, repeats: true) { [weak self] _ in
                guard let self else { return }
                self.angle -= 30
                self.needsDisplay = true
            }
            RunLoop.main.add(timer!, forMode: .common) // also while a menu is open
        } else if !on {
            timer?.invalidate()
            timer = nil
        }
    }

    override func removeFromSuperview() {
        spin(false)
        super.removeFromSuperview()
    }

    override func draw(_ dirty: NSRect) {
        let r = bounds.insetBy(dx: 1.5, dy: 1.5)
        NSColor.windowBackgroundColor.withAlphaComponent(0.85).setFill()
        NSBezierPath(ovalIn: bounds).fill()
        let track = NSBezierPath(ovalIn: r)
        track.lineWidth = 1.5
        NSColor.labelColor.withAlphaComponent(0.3).setStroke()
        track.stroke()
        let arc = NSBezierPath()
        let start = fraction < 0 ? angle : 90
        let length = fraction < 0 ? 90 : 360 * max(0, min(1, fraction))
        arc.appendArc(withCenter: NSPoint(x: bounds.midX, y: bounds.midY), radius: r.width / 2,
                      startAngle: start, endAngle: start - length, clockwise: true)
        arc.lineWidth = 2
        arc.lineCapStyle = .round
        NSColor.controlAccentColor.setStroke()
        arc.stroke()
    }
}

final class Bar: NSObject, NSMenuDelegate {
    /** Apple's menu-bar icons are about 16–18 pt tall in a 22 pt bar. */
    static let size: CGFloat = 18
    /** Variable length: macOS sizes the item to the image and centres it (a fixed length left it off-centre). */
    let item = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
    let menu = NSMenu()
    private var expected = 0
    private var incoming: [[String]] = []
    private var isOpen = false
    /** Like Telegram: while the window is open there's nothing to bring, so a left click opens the menu as well. */
    private var leftOpensMenu = false

    override init() {
        super.init()
        menu.autoenablesItems = false
        menu.delegate = self
        item.button?.image = Bar.glyph()
        item.button?.imagePosition = .imageOnly
        item.button?.target = self
        item.button?.action = #selector(clicked)
        item.button?.sendAction(on: [.leftMouseUp, .rightMouseUp])
        if let button = item.button {
            unreadDot.wantsLayer = true
            unreadDot.layer?.backgroundColor = NSColor.systemRed.cgColor
            unreadDot.layer?.cornerRadius = Bar.dot / 2
            unreadDot.isHidden = true
            unreadDot.setAccessibilityElement(false) // the count and the tooltip say it
            button.addSubview(unreadDot)
            ring.isHidden = true
            ring.setAccessibilityElement(false)
            button.addSubview(ring)
            button.postsFrameChangedNotifications = true
            NotificationCenter.default.addObserver(forName: NSView.frameDidChangeNotification, object: button, queue: .main) { [weak self] _ in
                self?.placeDot()
            }
        }
    }

    /**
     * A red dot on the icon's top-right corner while there are unread chats. A view of its own: the icon is a template
     * (macOS paints it for the bar), and a template can't keep a colour.
     */
    static let dot: CGFloat = 7
    private let unreadDot = NSView(frame: NSRect(x: 0, y: 0, width: Bar.dot, height: Bar.dot))
    static let ringSize: CGFloat = 9
    private let ring = Ring(frame: NSRect(x: 0, y: 0, width: Bar.ringSize, height: Bar.ringSize))

    private func placeDot() {
        guard let button = item.button, let cell = button.cell as? NSButtonCell else { return }
        let icon = cell.imageRect(forBounds: button.bounds)
        // The button is flipped: y grows downwards, so the icon's top is its minY.
        unreadDot.frame = NSRect(x: icon.maxX - Bar.dot + 1, y: icon.minY - 1, width: Bar.dot, height: Bar.dot)
        // Lower right corner, where the dot isn't.
        ring.frame = NSRect(x: icon.maxX - Bar.ringSize + 1, y: icon.maxY - Bar.ringSize + 1, width: Bar.ringSize, height: Bar.ringSize)
    }

    /**
     * A speech bubble with three dots cut out, as in the app's icon. Vector, so it's sharp at any scale; a template,
     * so macOS gives it the menu bar's colour.
     */
    static func glyph() -> NSImage {
        let image = NSImage(size: NSSize(width: size, height: size), flipped: false) { _ in
            NSColor.black.setFill()
            NSBezierPath(roundedRect: NSRect(x: 1.5, y: 4.5, width: 15, height: 11.5), xRadius: 4.5, yRadius: 4.5).fill()
            let tail = NSBezierPath()
            tail.move(to: NSPoint(x: 4.5, y: 5.5))
            tail.line(to: NSPoint(x: 3, y: 1.5))
            tail.curve(to: NSPoint(x: 9, y: 5), controlPoint1: NSPoint(x: 5.5, y: 2.2), controlPoint2: NSPoint(x: 7.5, y: 3.5))
            tail.close()
            tail.fill()
            NSGraphicsContext.current?.compositingOperation = .destinationOut
            for x in [5.5, 9.0, 12.5] {
                NSBezierPath(ovalIn: NSRect(x: x - 1.25, y: 9, width: 2.5, height: 2.5)).fill()
            }
            return true
        }
        image.isTemplate = true
        image.accessibilityDescription = "Unichat"
        return image
    }

    /** A status item with a menu opens it on any click: it only has one while it's showing. */
    @objc private func clicked() {
        let event = NSApp.currentEvent
        if leftOpensMenu || event?.type == .rightMouseUp || event?.modifierFlags.contains(.control) == true {
            showMenu()
        } else {
            emit("show") // Unichat brings its window and asks for "front"
        }
    }

    private func showMenu() {
        item.menu = menu
        item.button?.performClick(nil)
    }

    func handle(_ line: String) {
        let parts = line.components(separatedBy: "\t")
        switch parts[0] {
        case "open": // as if right clicked, or closes it if open (lets tests capture the highlight and the open menu)
            if isOpen { menu.cancelTracking() } else { showMenu() }
        case "press":
            item.button?.performClick(nil)
        case "front":
            bringUnichatForward(windowHere: parts.count > 1 && parts[1] == "1")
        case "leftmenu":
            leftOpensMenu = parts.count > 1 && parts[1] == "1"
        case "count":
            let text = parts.count > 1 ? parts[1] : ""
            item.button?.title = text
            item.button?.font = NSFont.monospacedDigitSystemFont(ofSize: NSFont.smallSystemFontSize + 1, weight: .semibold)
            item.button?.imagePosition = text.isEmpty ? .imageOnly : .imageLeading
            unreadDot.isHidden = text.isEmpty
            placeDot()
        case "tip":
            item.button?.toolTip = parts.count > 1 ? parts[1] : nil
        case "menu":
            expected = parts.count > 1 ? Int(parts[1]) ?? 0 : 0
            incoming = []
            if expected == 0 { apply() }
        case "item", "sep":
            guard expected > 0 else { return }
            incoming.append(parts)
            if incoming.count == expected { apply() }
        case "notify":
            guard parts.count >= 5 else { return }
            notes.post(chat: parts[1], sound: parts[2] == "1", title: parts[3], body: parts[4])
        case "clear":
            if parts.count > 1 { notes.clear(chat: parts[1]) }
        case "hotkey":
            hotkey.set(on: parts.count > 1 && parts[1] == "1")
        case "progress":
            let value = parts.count > 1 ? Double(parts[1]) : nil
            ring.isHidden = value == nil
            ring.fraction = CGFloat(value ?? 0)
            if value == nil { ring.fraction = 0 } // stops the spinning
            placeDot()
        default:
            break
        }
    }

    /** Same shape as the open menu: update in place (safe while it is showing); otherwise rebuild. */
    private func apply() {
        let sameShape = menu.items.count == incoming.count
            && zip(menu.items, incoming).allSatisfy { $0.isSeparatorItem == ($1[0] == "sep") }
        if !sameShape {
            menu.removeAllItems()
            for p in incoming {
                menu.addItem(p[0] == "sep" ? .separator() : NSMenuItem(title: "", action: #selector(pick(_:)), keyEquivalent: ""))
            }
        }
        for (mi, p) in zip(menu.items, incoming) where p[0] == "item" && p.count >= 5 {
            mi.target = self
            mi.tag = Int(p[1]) ?? -1
            mi.isEnabled = p[2] == "1"
            mi.state = p[3] == "1" ? .on : .off
            mi.title = p[4]
        }
        expected = 0
    }

    func menuWillOpen(_ menu: NSMenu) { isOpen = true }
    func menuDidClose(_ menu: NSMenu) {
        isOpen = false
        item.menu = nil
    }

    @objc func pick(_ sender: NSMenuItem) {
        emit("click\t\(sender.tag)")
    }
}

let app = NSApplication.shared
app.setActivationPolicy(.accessory)
let notes = Notes()
// Only from the bundle: outside one, UNUserNotificationCenter aborts the process.
if Bundle.main.bundleIdentifier != nil { notes.setUp() } else { emit("notify-auth\t0") }
let hotkey = Hotkey()
let bar = Bar()
let screen = Screen()
screen.watch()
Thread {
    while let line = readLine() {
        // not DispatchQueue.main: it waits while the menu is open; these modes also run during menu tracking
        RunLoop.main.perform(inModes: [.common, .eventTracking]) { bar.handle(line) }
        CFRunLoopWakeUp(CFRunLoopGetMain())
    }
    DispatchQueue.main.async { exit(0) }
}.start()
app.run()
