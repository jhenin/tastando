package org.musictouch.synth

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer

/** The few functions of libfluidsynth (2.x, LGPL-2.1) used here, under their C names. */
@Suppress("FunctionName")
internal interface FluidLib : Library {
    fun new_fluid_settings(): Pointer?
    fun delete_fluid_settings(settings: Pointer)
    fun fluid_settings_setstr(settings: Pointer, name: String, value: String): Int
    fun fluid_settings_setnum(settings: Pointer, name: String, value: Double): Int
    fun fluid_settings_setint(settings: Pointer, name: String, value: Int): Int

    fun new_fluid_synth(settings: Pointer): Pointer?
    fun delete_fluid_synth(synth: Pointer)
    fun fluid_synth_sfload(synth: Pointer, file: String, resetPresets: Int): Int
    fun fluid_synth_noteon(synth: Pointer, channel: Int, key: Int, velocity: Int): Int
    fun fluid_synth_noteoff(synth: Pointer, channel: Int, key: Int): Int
    fun fluid_synth_all_notes_off(synth: Pointer, channel: Int): Int
    fun fluid_synth_program_change(synth: Pointer, channel: Int, program: Int): Int
    fun fluid_synth_cc(synth: Pointer, channel: Int, control: Int, value: Int): Int
    fun fluid_synth_set_channel_type(synth: Pointer, channel: Int, type: Int): Int
    fun fluid_synth_write_float(
        synth: Pointer, frames: Int, left: FloatArray, leftOffset: Int, leftStep: Int,
        right: FloatArray, rightOffset: Int, rightStep: Int,
    ): Int

    fun new_fluid_audio_driver(settings: Pointer, synth: Pointer): Pointer?
    fun delete_fluid_audio_driver(driver: Pointer)

    fun new_fluid_sequencer2(useSystemTimer: Int): Pointer?
    fun delete_fluid_sequencer(sequencer: Pointer)
    fun fluid_sequencer_register_fluidsynth(sequencer: Pointer, synth: Pointer): Short
    fun fluid_sequencer_get_tick(sequencer: Pointer): Int
    fun fluid_sequencer_send_at(sequencer: Pointer, event: Pointer, time: Int, absolute: Int): Int
    fun fluid_sequencer_remove_events(sequencer: Pointer, source: Short, destination: Short, type: Int)

    fun new_fluid_event(): Pointer?
    fun delete_fluid_event(event: Pointer)
    fun fluid_event_set_source(event: Pointer, source: Short)
    fun fluid_event_set_dest(event: Pointer, destination: Short)
    fun fluid_event_noteon(event: Pointer, channel: Int, key: Short, velocity: Short)
    fun fluid_event_noteoff(event: Pointer, channel: Int, key: Short)
    fun fluid_event_control_change(event: Pointer, channel: Int, control: Short, value: Int)

    companion object {
        /** The library, or null if it is not installed. */
        val instance: FluidLib? by lazy {
            // The versioned name is what a Linux system has without the development package.
            listOf("fluidsynth", "libfluidsynth.so.3").firstNotNullOfOrNull { name ->
                try { Native.load(name, FluidLib::class.java) } catch (_: UnsatisfiedLinkError) { null }
            }
        }
    }
}
