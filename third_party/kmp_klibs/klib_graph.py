"""Dependency graph for resolve_lock.py, traversed in the order Gradle's DependencyGraphBuilder uses.

Version choice alone would be "highest wins"; the queue, deferral and pending-constraint rules exist
because the lock must list klibs in Gradle's order, which is the order the compiler sees.
"""

import collections
import functools
import io
import json
import zipfile

from klib_maven import (
    NotFound,
    Request,
    ResolveError,
    artifact_path,
    conflict_order,
    intersect_excludes,
    is_excluded,
    parse_request,
    pom_metadata,
    select_variant,
    sha256_of,
)

ROOT = ""  # the graph's root node; no real module has an empty name


class Edge:
    def __init__(self, source, request):
        self.source = source
        self.request = request


class Module:
    def __init__(self, name):
        self.name = name
        self.incoming = []  # attached edges, in attach order
        self.outgoing = []  # edges this node created, attached or pending
        self.pending = []  # constraint edges waiting for a hard dependency
        self.wanted = set()  # hard edges created towards this module, attached or about to be
        self.deferred = None  # the hard edge held back until the constraints it woke have arrived
        self.version = None
        self.expanded = None  # (version, excludes) the outgoing edges were built from

    def hard(self):
        return any(not e.request.constraint for e in self.incoming)


class Graph:
    def __init__(self, repository, usage, roots, excludes, target="wasmJs"):
        self.target = target
        self.repository = repository
        self.usage = usage
        self.excludes = frozenset(excludes)
        self.roots = roots
        self.modules = {ROOT: Module(ROOT)}  # insertion order is discovery order
        self.queue = collections.deque()
        self.queued = set()

    def metadata(self, module, version):
        path = artifact_path(module, version, f"{module.split(':')[1]}-{version}.module")
        try:
            return json.loads(self.repository.fetch(path))
        except ValueError as e:
            raise ResolveError(f"{path}: not JSON; delete it from {self.repository.cache} and retry") from e
        except NotFound:
            pom = path[: -len("module")] + "pom"
            return pom_metadata(f"{module}:{version}", self.repository.fetch(pom), self.usage)

    def platform(self, module):
        kinds = {e.request.platform for e in self.modules[module].incoming if not e.request.constraint}
        if len(kinds) > 1:
            raise ResolveError(f"{module}: requested both as a library and as a platform; not supported")
        return True in kinds

    def variant(self, module):
        metadata = self.metadata(module, self.modules[module].version)
        if metadata.get("pom"):
            return metadata["variants"][0]
        return select_variant(metadata, self.usage, self.platform(module), module, self.target)

    def requests(self, name):
        if name == ROOT:
            return self.roots
        variant = self.variant(name)
        target = variant.get("available-at")
        if target:
            return [Request(f"{target['group']}:{target['module']}", target["version"], False, False, False, frozenset())]
        return [parse_request(d, False) for d in variant.get("dependencies", [])] + [
            parse_request(d, True) for d in variant.get("dependencyConstraints", [])
        ]

    def node_excludes(self, name):
        if name == ROOT:
            return self.excludes
        paths = [
            self.node_excludes_of_source(e) | e.request.excludes
            for e in self.modules[name].incoming
            if not e.request.constraint
        ]
        return functools.reduce(intersect_excludes, paths) if paths else self.excludes

    def node_excludes_of_source(self, edge):
        expanded = self.modules[edge.source].expanded
        return expanded[1] if expanded else self.excludes

    def enqueue(self, name, front=False):
        # Keyed by version: an upgraded module joins the back of the queue, not its old version's place.
        key = (name, self.modules[name].version)
        if key not in self.queued:
            self.queued.add(key)
            (self.queue.appendleft if front else self.queue.append)(key)

    def resolve(self):
        self.enqueue(ROOT)
        for _ in range(100_000):
            if not self.queue:
                self.verify()
                return self
            key = self.queue.popleft()
            self.queued.discard(key)
            if self.modules[key[0]].version == key[1]:
                self.visit(key[0])
        raise ResolveError("dependency graph did not settle")

    def verify(self):
        """Checks the finished graph from the root, independently of how traversal got there."""
        reached, todo = {ROOT}, [ROOT]
        requests = []
        while todo:
            name = todo.pop()
            excludes = self.node_excludes(name)
            for r in self.requests(name):
                if is_excluded(r.module, excludes):
                    continue
                requests.append(r)
                if not r.constraint and r.module not in reached:
                    target = self.modules.get(r.module)
                    if not target or not target.hard() or target.version is None:
                        raise ResolveError(f"{r.module}: required by {name or 'the root'} but not resolved")
                    reached.add(r.module)
                    todo.append(r.module)
        for r in requests:
            if r.module in reached and r.version:
                chosen = self.modules[r.module].version
                if conflict_order(chosen, r.version) < 0:
                    raise ResolveError(f"{r.module}: resolved {chosen}, below the required {r.version}")
        orphans = sorted(n for n, m in self.modules.items() if m.hard() and n not in reached)
        if orphans:
            raise ResolveError(f"resolved but not reachable from the root: {orphans}")

    def visit(self, name):
        node = self.modules[name]
        if name != ROOT and not node.hard():
            self.remove_outgoing(name)
            return
        if name != ROOT and node.version is None:
            return  # a versionless dependency; the constraint that versions it will queue this again
        state = (node.version, self.node_excludes(name))
        if node.expanded != state:
            self.remove_outgoing(name)
            node.expanded = state
            node.outgoing = [Edge(name, r) for r in self.requests(name) if not is_excluded(r.module, state[1])]
            edges = [e for e in node.outgoing if self.link(e)]
        else:
            # Only constraints whose module has since gained a hard dependency are new.
            edges = [e for e in node.outgoing if self.can_activate(e)]
        # As in Gradle: create every edge, then pick every target's version, then attach. The order of
        # these steps decides where an upgraded module lands in the queue.
        for edge in edges:
            self.choose_version(edge)
        for edge in edges:
            if node.expanded != state:  # this node's own version changed under it
                return
            self.attach(edge)

    def link(self, edge):
        """Registers a new edge; False if it is a constraint that has nothing to constrain yet."""
        target = self.modules.setdefault(edge.request.module, Module(edge.request.module))
        if edge.request.constraint:
            if not target.wanted:
                target.pending.append(edge)
                return False
        else:
            if not target.wanted and target.pending:
                target.deferred = edge
                for waiting in target.pending:
                    self.enqueue(waiting.source, front=True)
            target.wanted.add(edge)
        return True

    def can_activate(self, edge):
        target = self.modules[edge.request.module]
        return edge in target.pending and bool(target.wanted)

    def choose_version(self, edge):
        target = self.modules[edge.request.module]
        if edge is target.deferred or not target.wanted:
            return
        held = [target.deferred] if edge.request.constraint and target.deferred else []
        before = target.version
        self.select(target, [edge, *held])
        if before is not None and target.version != before and target.incoming:
            self.enqueue(target.name)

    def attach(self, edge):
        target = self.modules[edge.request.module]
        # An edge released early by remove_outgoing is still on its source's list to attach.
        if edge is target.deferred or edge in target.incoming:
            return
        if edge.request.constraint and target.deferred:
            held, target.deferred = target.deferred, None
            self.attach(held)
        if edge in target.pending:
            target.pending.remove(edge)
        target.incoming.append(edge)
        self.select(target)
        self.enqueue(target.name)

    def select(self, node, arriving=()):
        edges = [*node.incoming, *arriving]
        versions = [e.request.version for e in edges if e.request.version]
        strict = {e.request.version for e in edges if e.request.strictly}
        best = None
        for version in versions:
            if best is None or conflict_order(version, best) > 0:
                best = version
        if strict:
            if len(strict) > 1 or conflict_order(best, max(strict)) > 0:
                raise ResolveError(f"{node.name}: strict version {sorted(strict)} conflicts with {sorted(set(versions))}")
            best = next(iter(strict))
        if best != node.version:
            node.version = best
            if node.expanded:
                self.remove_outgoing(node.name)

    def remove_outgoing(self, name):
        node = self.modules[name]
        edges, node.outgoing, node.expanded = node.outgoing, [], None
        for edge in edges:
            target = self.modules[edge.request.module]
            target.wanted.discard(edge)
            if target.deferred is edge:
                target.deferred = None
            if edge in target.pending:
                target.pending.remove(edge)
                if target.deferred and not target.pending:
                    # The constraints it was waiting for are gone, so nothing else would attach it.
                    held, target.deferred = target.deferred, None
                    self.attach(held)
            if edge in target.incoming:
                target.incoming.remove(edge)
                if not target.hard():
                    # Constraints go back to waiting until something depends on the module again.
                    target.pending.extend(target.incoming)
                    target.incoming = []
                    target.version = None
                    self.enqueue(target.name, front=True)
                else:
                    self.select(target)
                    self.enqueue(target.name)

    def consumers_first(self):
        """Modules in the order Gradle lists their artifacts."""
        queue = collections.deque(n for n, m in self.modules.items() if n == ROOT or m.hard())
        seen, done, order = set(), set(), []
        while queue:
            name = queue[0]
            if name in done:
                queue.popleft()
                continue
            if name not in seen:
                seen.add(name)
                consumers = [e.source for e in self.modules[name].incoming if e.source not in seen]
                if consumers:
                    queue.extendleft(reversed(consumers))
                    continue
            queue.popleft()
            done.add(name)
            order.append(name)
        return order

    def klibs(self):
        """[(gav, path, sha256, bytes)] of the real klibs on this classpath, in order."""
        found = []
        for name in self.consumers_first():
            if name == ROOT or self.platform(name):
                continue
            version = self.modules[name].version
            variant = self.variant(name)
            if "available-at" in variant:
                continue
            for entry in variant.get("files", []):
                if not entry["name"].endswith(".klib"):
                    continue
                path = artifact_path(name, version, entry["url"])
                if not entry.get("sha256"):
                    raise ResolveError(f"{name}:{version}: {entry['name']} is published without a sha256")
                data = self.repository.fetch(path, entry["sha256"])
                # Some publications ship an empty placeholder klib, which the Kotlin plugin leaves off.
                with zipfile.ZipFile(io.BytesIO(data)) as klib:
                    if "default/manifest" not in klib.namelist():
                        continue
                found.append((f"{name}:{version}", path, sha256_of(data), data))
        return found
