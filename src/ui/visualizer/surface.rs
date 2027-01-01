//! Фон волны и спектр рисуются сразу в окно. На кадр передаём только
//! параметры и 64 уровня, без растров размером с экран.

use iced::widget::shader::{self, Viewport};
use iced::{Color, Element, Length, Rectangle, mouse};

use super::BARS;
use crate::ui::theme;

const WAVE: u8 = 0;
const PLAYER: u8 = 1;
const FULLSCREEN: u8 = 2;

// У разных слоёв свои буферы: во время перехода в полный экран оба
// плеера видны одновременно, а iced готовит их до начала отрисовки.
#[derive(Debug, Clone, Copy)]
struct Surface<const LAYER: u8> {
    color: Color,
    base: Color,
    radius: f32,
    time: f32,
    pulse: f32,
    /// Откуда расходится спектр, доля ширины.
    center: f32,
    levels: [f32; BARS],
}

pub fn backdrop<'a, Message: 'a>(
    color: Color,
    radius: f32,
    time: f32,
    pulse: f32,
) -> Element<'a, Message> {
    Surface::<WAVE> {
        color,
        base: theme::surface_1(),
        radius,
        time,
        pulse,
        center: 0.5,
        levels: [0.0; BARS],
    }
    .view()
}

/// Спектр под плеером: расходится от точки `center` (доля ширины).
/// `fullscreen` — плеер поверх окна: у него свой слой.
pub fn bars<'a, Message: 'a>(
    levels: [f32; BARS],
    color: Color,
    radius: f32,
    center: f32,
    fullscreen: bool,
) -> Element<'a, Message> {
    if fullscreen {
        spectrum::<FULLSCREEN>(levels, color, radius, center).view()
    } else {
        spectrum::<PLAYER>(levels, color, radius, center).view()
    }
}

fn spectrum<const LAYER: u8>(
    levels: [f32; BARS],
    color: Color,
    radius: f32,
    center: f32,
) -> Surface<LAYER> {
    Surface {
        color,
        base: Color::BLACK,
        radius,
        time: 0.0,
        pulse: 0.0,
        center,
        levels,
    }
}

impl<const LAYER: u8> Surface<LAYER> {
    fn view<'a, Message: 'a>(self) -> Element<'a, Message> {
        iced::widget::shader(self)
            .width(Length::Fill)
            .height(Length::Fill)
            .into()
    }
}

impl<Message, const LAYER: u8> shader::Program<Message> for Surface<LAYER> {
    type State = ();
    type Primitive = Self;

    fn draw(&self, _: &(), _: mouse::Cursor, _: Rectangle) -> Self {
        *self
    }
}

/// Четыре вектора параметров и шестнадцать векторов спектра в surface.wgsl.
const BUFFER_SIZE: usize = (16 + BARS) * 4;

impl<const LAYER: u8> shader::Primitive for Surface<LAYER> {
    type Pipeline = Pipeline<LAYER>;

    fn prepare(
        &self,
        pipeline: &mut Self::Pipeline,
        _: &wgpu::Device,
        queue: &wgpu::Queue,
        bounds: &Rectangle,
        viewport: &Viewport,
    ) {
        let scale = viewport.scale_factor();
        let values = [
            bounds.width * scale,
            bounds.height * scale,
            self.radius * scale,
            scale,
            self.color.r,
            self.color.g,
            self.color.b,
            self.color.a,
            self.base.r,
            self.base.g,
            self.base.b,
            self.base.a,
            self.time,
            self.pulse,
            f32::from(pipeline.srgb),
            self.center,
        ];
        let mut bytes = [0; BUFFER_SIZE];
        for (chunk, value) in bytes
            .as_chunks_mut::<4>()
            .0
            .iter_mut()
            .zip(values.into_iter().chain(self.levels))
        {
            *chunk = value.to_le_bytes();
        }
        queue.write_buffer(&pipeline.uniforms, 0, &bytes);
    }

    fn draw(&self, pipeline: &Self::Pipeline, pass: &mut wgpu::RenderPass<'_>) -> bool {
        pass.set_pipeline(&pipeline.render);
        pass.set_bind_group(0, &pipeline.group, &[]);
        pass.draw(0..3, 0..1);
        true
    }
}

struct Pipeline<const LAYER: u8> {
    render: wgpu::RenderPipeline,
    group: wgpu::BindGroup,
    uniforms: wgpu::Buffer,
    srgb: bool,
}

impl<const LAYER: u8> shader::Pipeline for Pipeline<LAYER> {
    fn new(device: &wgpu::Device, _: &wgpu::Queue, format: wgpu::TextureFormat) -> Self {
        let label = Some(if LAYER == WAVE {
            "Фон волны"
        } else {
            "Спектр плеера"
        });
        let module = device.create_shader_module(wgpu::ShaderModuleDescriptor {
            label,
            source: wgpu::ShaderSource::Wgsl(include_str!("surface.wgsl").into()),
        });
        let render = device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
            label,
            layout: None,
            vertex: wgpu::VertexState {
                module: &module,
                entry_point: Some("vertex"),
                compilation_options: Default::default(),
                buffers: &[],
            },
            fragment: Some(wgpu::FragmentState {
                module: &module,
                entry_point: Some(if LAYER == WAVE { "wave" } else { "bars" }),
                compilation_options: Default::default(),
                targets: &[Some(wgpu::ColorTargetState {
                    format,
                    blend: Some(wgpu::BlendState::ALPHA_BLENDING),
                    write_mask: wgpu::ColorWrites::ALL,
                })],
            }),
            primitive: Default::default(),
            depth_stencil: None,
            multisample: Default::default(),
            multiview: None,
            cache: None,
        });
        let uniforms = device.create_buffer(&wgpu::BufferDescriptor {
            label,
            size: BUFFER_SIZE as u64,
            usage: wgpu::BufferUsages::UNIFORM | wgpu::BufferUsages::COPY_DST,
            mapped_at_creation: false,
        });
        let group = device.create_bind_group(&wgpu::BindGroupDescriptor {
            label,
            layout: &render.get_bind_group_layout(0),
            entries: &[wgpu::BindGroupEntry {
                binding: 0,
                resource: uniforms.as_entire_binding(),
            }],
        });
        Self {
            render,
            uniforms,
            group,
            srgb: format.is_srgb(),
        }
    }
}
