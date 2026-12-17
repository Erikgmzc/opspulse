INSERT INTO services (code, name, description, endpoint_url, error_threshold, window_minutes)
VALUES
    ('BOOKING_SYNC', 'Sincronización de Reservas', 'Integración de reservas y disponibilidad con canales externos.', 'http://simulator:8000/integrations/bookings', 3, 10),
    ('PAYMENT_GW', 'Pasarela de Pagos', 'Validación y confirmación de cobros de clientes.', 'http://simulator:8000/integrations/payments', 2, 5),
    ('NOTIFY_EMAIL', 'Notificaciones Email', 'Envío de confirmaciones y alertas de estado.', 'http://simulator:8000/integrations/notifications', 5, 15)
ON CONFLICT (code) DO NOTHING;
