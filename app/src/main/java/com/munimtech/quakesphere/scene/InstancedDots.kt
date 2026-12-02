// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.scene

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Transform

/**
 * One GPU-instanced batch of identical dots (one mesh, one material): a single entity whose ModelComponent
 * carries a MeshInstancesResource (PICO Spatial SDK 6.3.4), so the whole batch costs about one draw call
 * however many dots it holds. Each dot is an instance with a string id and its own transform (position and
 * size), in the parent entity's space. Main thread only, like every entity call.
 */
internal class InstancedDots(
    batchName: String,
    mesh: MeshResource,
    material: PhysicallyBasedMaterial,
    parent: Entity,
) {
    val entity = Entity().apply { setName(batchName) }
    private val model = ModelComponent(mesh, material)
    private val instances: MeshInstancesResource = MeshInstancesResource.create(batchName)
    private val ids = HashSet<String>()

    init {
        model.meshInstances = instances
        entity.components.set(model)
        // Re-read and re-set, in case the engine copied the component when it was attached.
        entity.components[ModelComponent::class.java]?.let {
            if (it.meshInstances == null) {
                it.meshInstances = instances
                entity.components.set(it)
            }
        }
        entity.enabled = false
        parent.addChild(entity)
    }

    val size: Int get() = ids.size

    /** Adds the dot [id], or moves/resizes it if it is already in this batch. */
    fun put(id: String, transform: Transform) {
        if (ids.contains(id)) {
            instances.update(id, transform)
        } else {
            instances.add(MeshInstancesResource.Instance(id, transform))
            ids += id
        }
        // selfEnabled is the entity's own flag; `enabled` reads back the state in the hierarchy.
        if (!entity.selfEnabled) entity.enabled = true
    }

    fun remove(id: String) {
        if (ids.remove(id)) instances.remove(id)
        if (ids.isEmpty()) entity.enabled = false
    }

    fun clear() {
        if (ids.isNotEmpty()) instances.removeAll()
        ids.clear()
        entity.enabled = false
    }

    fun destroy() {
        clear()
        entity.destroy()
        instances.close()
    }
}
