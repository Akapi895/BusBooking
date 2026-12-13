// Forms follow the existing create/update DTOs; statuses are sent only on supported updates.
(() => {
  const text = (name, label, maxLength = 100, type = 'text') => ({ name, label, maxLength, type });
  const ref = (name, label, source) => ({ name, label, source, type: 'select' });
  const integer = (name, label) => ({ name, label, type: 'number', min: 1, max: 2147483647, step: 1 });
  window.BusBookingAdminResources = {
    locations: { title: 'Địa điểm', fields: [text('name', 'Tên địa điểm'), text('province', 'Tỉnh / Thành phố'), text('address', 'Địa chỉ', 255)] },
    operators: { title: 'Nhà xe', statuses: ['ACTIVE', 'INACTIVE'], fields: [text('name', 'Tên nhà xe'), text('address', 'Địa chỉ', 255), text('phone', 'Số điện thoại', 20, 'tel'), text('email', 'Email', 100, 'email')] },
    routes: { title: 'Tuyến đường', statuses: ['ACTIVE', 'INACTIVE'], fields: [ref('originId', 'Điểm đi', 'locations'), ref('destinationId', 'Điểm đến', 'locations'), integer('estimatedDurationMinutes', 'Thời gian dự kiến (phút)')] },
    vehicles: { title: 'Phương tiện', statuses: ['ACTIVE', 'INACTIVE', 'MAINTENANCE'], fields: [ref('operatorId', 'Nhà xe', 'operators'), text('licensePlate', 'Biển số', 20), text('vehicleType', 'Loại xe', 50), integer('seatCapacity', 'Sức chứa')] },
    trips: { title: 'Chuyến xe', paged: true, fields: [ref('routeId', 'Tuyến đường', 'routes'), ref('vehicleId', 'Phương tiện', 'vehicles'), { name: 'departureTime', label: 'Khởi hành (giờ Việt Nam)', type: 'datetime-local', step: 1 }, { name: 'arrivalTime', label: 'Đến nơi (giờ Việt Nam)', type: 'datetime-local', step: 1 }, { name: 'price', label: 'Giá vé (VND)', type: 'number', min: 0, max: '9999999999.99', step: '0.01' }] },
    bookings: { title: 'Đặt vé', paged: true },
    'audit-logs': { title: 'Nhật ký kiểm toán', paged: true },
  };
})();
