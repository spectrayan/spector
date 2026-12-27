/*
 * Copyright 2026 Spectrayan
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.spectrayan.spector.metrics.observation;

import com.spectrayan.spector.config.ObservabilityConfig;
import com.spectrayan.spector.memory.SpectorMemory;
import com.spectrayan.spector.memory.index.IndexPlaneCoordinator;
import com.spectrayan.spector.memory.index.IndexStats;
import com.spectrayan.spector.memory.index.ManagedIndex;
import com.spectrayan.spector.metrics.ObservedSpectorMemory;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpectorMemoryGaugesTest {

    @Mock
    private SpectorMemory mockMemory;

    @Mock
    private SpectorMemory mockMemoryA;

    @Mock
    private SpectorMemory mockMemoryB;

    @Test
    @DisplayName("Gauges with namespace tag produce tagged meters")
    void gaugesWithNamespaceTag_producesTaggedMeters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SpectorMemoryGauges gauges = new SpectorMemoryGauges(mockMemory, "ns-alpha");
        
        when(mockMemory.totalMemories()).thenReturn(42);
        gauges.bindTo(registry);

        Gauge gauge = registry.find("spector.memory.count")
                .tag("spector.namespace", "ns-alpha")
                .gauge();

        assertThat(gauge).isNotNull();
        assertThat(gauge.value()).isEqualTo(42.0);
    }

    @Test
    @DisplayName("Gauges without namespace produce untagged meters")
    void gaugesWithoutNamespace_producesUntaggedMeters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SpectorMemoryGauges gauges = new SpectorMemoryGauges(mockMemory);
        
        when(mockMemory.totalMemories()).thenReturn(15);
        gauges.bindTo(registry);

        Gauge gauge = registry.find("spector.memory.count").gauge();

        assertThat(gauge).isNotNull();
        assertThat(gauge.getId().getTags())
                .noneMatch(tag -> tag.getKey().equals("spector.namespace"));
        assertThat(gauge.value()).isEqualTo(15.0);
    }

    @Test
    @DisplayName("Two namespaces produce distinct series")
    void twoNamespaces_producesDistinctSeries() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        
        SpectorMemoryGauges gaugesA = new SpectorMemoryGauges(mockMemoryA, "ns-a");
        SpectorMemoryGauges gaugesB = new SpectorMemoryGauges(mockMemoryB, "ns-b");
        
        when(mockMemoryA.totalMemories()).thenReturn(100);
        when(mockMemoryB.totalMemories()).thenReturn(200);
        
        gaugesA.bindTo(registry);
        gaugesB.bindTo(registry);

        Gauge gaugeA = registry.find("spector.memory.count")
                .tag("spector.namespace", "ns-a")
                .gauge();
                
        Gauge gaugeB = registry.find("spector.memory.count")
                .tag("spector.namespace", "ns-b")
                .gauge();

        assertThat(gaugeA).isNotNull();
        assertThat(gaugeA.value()).isEqualTo(100.0);
        assertThat(gaugeB).isNotNull();
        assertThat(gaugeB.value()).isEqualTo(200.0);
    }

    @Test
    @DisplayName("Quarantined hypergraph vertices gauge reports live count with namespace tag")
    void quarantinedVerticesGauge_reportsLiveCountWithNamespaceTag() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        IndexPlaneCoordinator coordinator = org.mockito.Mockito.mock(IndexPlaneCoordinator.class);
        when(mockMemory.indexPlaneCoordinator()).thenReturn(coordinator);
        when(coordinator.quarantinedCount()).thenReturn(3, 1);

        new SpectorMemoryGauges(mockMemory, "ns-quarantine").bindTo(registry);

        Gauge gauge = registry.find("spector.index.hypergraph.quarantined.vertices")
                .tag("spector.namespace", "ns-quarantine")
                .gauge();

        assertThat(gauge).isNotNull();
        assertThat(gauge.value()).isEqualTo(3.0);
        assertThat(gauge.value()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Quarantined vertices gauge is absent without an index plane coordinator")
    void quarantinedVerticesGauge_absentWithoutCoordinator() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new SpectorMemoryGauges(mockMemory).bindTo(registry);

        assertThat(registry.find("spector.index.hypergraph.quarantined.vertices").gauge()).isNull();
    }

    @Test
    @DisplayName("Host gauges are bound once and not duplicated on multiple namespace openings")
    void hostGauges_boundOnce_notDuplicated() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        SpectorHostGauges.instance().resetForTesting();
        SpectorHostGauges.instance().bindTo(registry);
        // Second bind attempt should be a no-op
        SpectorHostGauges.instance().bindTo(registry);

        var pinnedGauges = registry.find("spector.memory.pinned.bytes").gauges();
        assertThat(pinnedGauges).hasSize(1);
    }

    @Test
    @DisplayName("Evicting a namespace removes only its meters via registry.remove")
    void evictNamespace_removesOnlyTargetMeters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        SpectorMemoryGauges gaugesA = new SpectorMemoryGauges(mockMemoryA, "ns-evict-a");
        SpectorMemoryGauges gaugesB = new SpectorMemoryGauges(mockMemoryB, "ns-evict-b");

        when(mockMemoryA.totalMemories()).thenReturn(10);
        when(mockMemoryB.totalMemories()).thenReturn(20);

        gaugesA.bindTo(registry);
        gaugesB.bindTo(registry);

        var gaugeA = registry.find("spector.memory.count").tag("spector.namespace", "ns-evict-a").gauge();
        var gaugeB = registry.find("spector.memory.count").tag("spector.namespace", "ns-evict-b").gauge();
        assertThat(gaugeA).isNotNull();
        assertThat(gaugeB).isNotNull();
        assertThat(gaugeA.value()).isEqualTo(10.0);
        assertThat(gaugeB.value()).isEqualTo(20.0);

        // Simulate NamespaceResolver.unbindNamespaceMeters("ns-evict-a")
        var toRemove = registry.getMeters().stream()
                .filter(m -> "ns-evict-a".equals(m.getId().getTag("spector.namespace")))
                .toList();
        for (var meter : toRemove) {
            registry.remove(meter);
        }

        // ns-evict-a should be gone, ns-evict-b remains
        assertThat(registry.find("spector.memory.count").tag("spector.namespace", "ns-evict-a").gauge()).isNull();
        assertThat(registry.find("spector.memory.count").tag("spector.namespace", "ns-evict-b").gauge()).isNotNull();
    }

    @Test
    @DisplayName("Gauges with namespace and tenant tags produce both spector.namespace and spector.tenant tags")
    void gaugesWithNamespaceAndTenantTag_producesTaggedMeters() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SpectorMemoryGauges gauges = new SpectorMemoryGauges(mockMemory, "ns-tenant-1", "acme");

        when(mockMemory.totalMemories()).thenReturn(77);
        gauges.bindTo(registry);

        Gauge gauge = registry.find("spector.memory.count")
                .tag("spector.namespace", "ns-tenant-1")
                .tag("spector.tenant", "acme")
                .gauge();

        assertThat(gauge).isNotNull();
        assertThat(gauge.value()).isEqualTo(77.0);
    }

    @Test
    @DisplayName("Index plane gauges are registered through an ObservedSpectorMemory wrapper")
    void indexPlaneGauges_registeredThroughObservedMemory() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ManagedIndex index = mock(ManagedIndex.class);
        when(index.name()).thenReturn("BM25");
        when(index.stats()).thenReturn(new IndexStats(100L, 200L, 300L, 4L, 5L));
        when(index.generation()).thenReturn(4L);
        IndexPlaneCoordinator coordinator = mock(IndexPlaneCoordinator.class);
        when(coordinator.quarantinedCount()).thenReturn(2);
        when(coordinator.registeredIndexes()).thenReturn(List.of(index));
        when(mockMemory.indexPlaneCoordinator()).thenReturn(coordinator);

        SpectorMemory observed = new ObservedSpectorMemory(
                mockMemory, ObservationRegistry.create(), ObservabilityConfig.DEFAULT);
        new SpectorMemoryGauges(observed, "ns-observed", "acme").bindTo(registry);

        assertGauge(registry, "spector.index.hypergraph.quarantined.vertices", 2.0);
        assertGauge(registry, "spector.memory.index.entries", 300.0);
        assertGauge(registry, "spector.memory.index.heap.bytes", 100.0);
        assertGauge(registry, "spector.memory.index.off_heap.bytes", 200.0);
        assertGauge(registry, "spector.memory.index.generation", 4.0);
    }

    private static void assertGauge(SimpleMeterRegistry registry, String name, double expected) {
        Gauge gauge = registry.find(name)
                .tag("spector.namespace", "ns-observed")
                .tag("spector.tenant", "acme")
                .gauge();

        assertThat(gauge).as(name).isNotNull();
        assertThat(gauge.value()).as(name).isEqualTo(expected);
    }
}
